// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package trashpickup;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import me.jxl.kiosk.plugins.PluginHost;

/**
 * Reads the pickup calendar with Home Assistant's calendar.get_events every 30 minutes and when the calendar
 * changes, and publishes the pickups as card data {@code trash}. Each minute it works the texts out again, so
 * "Tomorrow" becomes "Today" at midnight and today's pickup goes at the hour the settings say, without a fetch.
 * All state lives on the hub's own thread.
 */
final class Hub {
    static final String DATA_KEY = "trash";
    static final long FETCH_EVERY_MS = 30 * 60_000L;
    static final long RETRY_MS = 60_000L;

    private final PluginHost host;
    private final ScheduledExecutorService exec;
    private volatile boolean stopped;

    private String calendar;
    private int days = 14, hideAfter = 10;
    private List<Schedule.Type> types = new ArrayList<>();
    private List<Schedule.Event> events = Collections.emptyList();
    private boolean loaded, busy;
    private String error;
    private Map<String, Object> lastData;
    private String lastStatus = "";
    private ScheduledFuture<?> soon;
    /** For tests: the time the hub uses. */
    long fixedNow;

    Hub(PluginHost host) {
        this.host = host;
        this.exec = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "trash-pickup-hub");
            t.setDaemon(true);
            return t;
        });
    }

    void start(Map<String, Object> settings) {
        post(() -> apply(settings));
        exec.scheduleWithFixedDelay(() -> safely(this::fetch), FETCH_EVERY_MS, FETCH_EVERY_MS, TimeUnit.MILLISECONDS);
        long now = System.currentTimeMillis();
        exec.scheduleAtFixedRate(() -> safely(this::publish), 60_000 - now % 60_000 + 1_000, 60_000, TimeUnit.MILLISECONDS);
    }

    void configure(Map<String, Object> settings) { post(() -> apply(settings)); }

    void execute(String command) {
        if ("refresh".equals(command)) post(this::fetch);
    }

    void onEvent(String event, Map<String, Object> payload) {
        // The calendar's state and attributes change when its next event does: read it again, once things settle.
        if (calendar != null && event.equals("ks.ha.entity." + calendar)) post(() -> fetchSoon(5_000));
    }

    void stop() {
        stopped = true;
        exec.shutdownNow();
    }

    // Hub thread from here on.

    private void apply(Map<String, Object> s) {
        String next = Values.text(s.get("calendar"));
        if (next != null && !next.matches("calendar\\.[a-z0-9_]+")) next = null;
        days = (int) Math.round(num(s.get("days"), 14));
        hideAfter = (int) Math.round(num(s.get("hideAfter"), 10));
        types = Schedule.types(s.get("types"));
        if (next == null ? calendar != null : !next.equals(calendar)) {
            if (calendar != null) host.unsubscribe("ha.entity." + calendar);
            calendar = next;
            events = Collections.emptyList();
            loaded = false;
            if (calendar != null) host.subscribe("ha.entity." + calendar);
        }
        if (calendar == null) {
            error = "Choose the pickup calendar in the plugin's settings";
            publish();
            return;
        }
        fetch();
    }

    private void fetchSoon(long delay) {
        if (soon != null && !soon.isDone()) return;
        soon = exec.schedule(() -> safely(this::fetch), delay, TimeUnit.MILLISECONDS);
    }

    private void fetch() {
        if (calendar == null || busy) return;
        busy = true;
        String cal = calendar;
        long now = now();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("start_date_time", iso(startOfDay(now, 0)));
        data.put("end_date_time", iso(startOfDay(now, days + 1)));
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("type", "call_service");
        message.put("domain", "calendar");
        message.put("service", "get_events");
        message.put("target", Collections.singletonMap("entity_id", cal));
        message.put("service_data", data);
        message.put("return_response", true);
        host.haCall(message, (ok, result, err) -> post(() -> {
            busy = false;
            if (!cal.equals(calendar)) { fetch(); return; }
            if (ok) {
                events = Schedule.events(result, cal, TimeZone.getDefault());
                loaded = true;
                error = null;
            } else {
                error = String.valueOf(err).startsWith("service_validation_error") || String.valueOf(err).contains("not found")
                    ? cal + " was not found in Home Assistant" : "Home Assistant: " + err;
                fetchSoon(RETRY_MS);
            }
            publish();
        }));
    }

    private void publish() {
        long now = now();
        // Every pickup, for the popup and cards set to show them all, and each type's next one, for the rest.
        List<Map<String, Object>> pickups = Schedule.pickups(events, types, now, TimeZone.getDefault(),
            Locale.getDefault(), days, hideAfter, false);
        List<Map<String, Object>> next = Schedule.pickups(events, types, now, TimeZone.getDefault(),
            Locale.getDefault(), days, hideAfter, true);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("ready", loaded);
        data.put("error", error);
        data.put("days", days);
        data.put("pickups", pickups);
        data.put("next", next);
        // Only changes: the card draws again for each publish.
        if (!data.equals(lastData)) {
            lastData = data;
            try {
                host.publishCardData(DATA_KEY, data);
            } catch (RuntimeException e) {
                host.log("Card data refused: " + e.getMessage());
            }
        }
        String status = error != null ? error : !loaded ? "Reading " + calendar
            : pickups.isEmpty() ? "No pickups in the next " + days + " days"
            : "Next: " + pickups.get(0).get("label") + ", " + String.valueOf(pickups.get(0).get("day")).toLowerCase(Locale.ROOT)
                + ". " + pickups.size() + (pickups.size() == 1 ? " pickup" : " pickups") + " in " + days + " days";
        if (!status.equals(lastStatus)) {
            lastStatus = status;
            try { host.status(status, error != null); } catch (RuntimeException ignored) { /* Stopped. */ }
        }
    }

    private long now() { return fixedNow > 0 ? fixedNow : System.currentTimeMillis(); }

    private static long startOfDay(long now, int plusDays) {
        Calendar c = Calendar.getInstance(TimeZone.getDefault());
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.DAY_OF_MONTH, plusDays);
        return c.getTimeInMillis();
    }

    /** Local time with its offset, as Home Assistant reads it. */
    static String iso(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US);
        f.setTimeZone(TimeZone.getDefault());
        return f.format(new java.util.Date(ms));
    }

    private static double num(Object v, double fallback) {
        double n = Values.num(v);
        return Double.isFinite(n) ? n : fallback;
    }

    private void post(Runnable task) {
        if (stopped) return;
        try { exec.execute(() -> safely(task)); } catch (RuntimeException ignored) { /* Shut down. */ }
    }

    private void safely(Runnable task) {
        if (stopped) return;
        try {
            task.run();
        } catch (RuntimeException e) {
            if (!stopped) {
                try { host.log("Trash pickup: " + e); } catch (RuntimeException ignored) { /* Revoked. */ }
            }
        }
    }

    /** For tests: waits for queued work. */
    void drain() throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        exec.execute(done::countDown);
        done.await(5, TimeUnit.SECONDS);
    }
}
