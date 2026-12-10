// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package trashpickup;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import me.jxl.kiosk.plugins.PluginHost;

/** Runs on a plain JVM: the calendar response, types, the hide hour, grouping, texts and the hub. */
public final class TrashPickupTest {
    static final TimeZone AMS = TimeZone.getTimeZone("Europe/Amsterdam");
    static int checks;

    public static void main(String[] args) throws Exception {
        TimeZone.setDefault(AMS);
        Locale.setDefault(Locale.UK);
        days();
        matching();
        pickups();
        hideHour();
        hub();
        System.out.println("TrashPickupTest: " + checks + " checks passed");
    }

    /** The types in the manifest's defaults. */
    static List<Schedule.Type> defaults() {
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(row("Organic", "gft", "mdi:flower", "#CDDC39"));
        rows.add(row("Paper", "papier", "mdi:newspaper", "#2196F3"));
        rows.add(row("PBD", "pbd, plastic", "mdi:recycle-variant", "#FFC107"));
        rows.add(row("General waste", "restafval", "mdi:trash-can-outline", "#9E9E9E"));
        rows.add(row("", "", "mdi:dump-truck", "#926BC7"));
        return Schedule.types(rows);
    }

    /** A calendar.get_events response as Home Assistant returns it. */
    static Map<String, Object> response() {
        List<Object> events = new ArrayList<>();
        events.add(event("2026-12-10", "Papier"));                        // Today, all day.
        events.add(event("2026-12-11T07:00:00+01:00", "GFT"));            // Tomorrow, timed.
        events.add(event("2026-12-11", "GFT afval"));                     // Same type, same day: once.
        events.add(event("2026-12-15", "PMD/Plastic"));                   // "plastic" matches PBD.
        events.add(event("2026-12-15", "Restafval"));                     // Same day, second type.
        events.add(event("2026-12-18T06:30:00Z", "Kerstbomen"));          // No type: the catch-all.
        events.add(event("2026-12-24", "GFT"));                           // Organic again.
        events.add(event("2026-12-24", "Papier"));                        // Paper again.
        events.add(event("2026-12-31", "Papier"));                        // Past 14 days.
        Map<String, Object> cal = Collections.singletonMap("events", events);
        Map<String, Object> result = new HashMap<>();
        result.put("context", Collections.singletonMap("id", "x"));
        result.put("response", Collections.singletonMap("calendar.afval", cal));
        return result;
    }

    static void days() {
        long now = at(2026, 12, 10, 8, 47);
        eq(0, Schedule.daysBetween(now, "2026-12-10", AMS), "today");
        eq(1, Schedule.daysBetween(now, "2026-12-11", AMS), "tomorrow");
        eq(-1, Schedule.daysBetween(now, "2026-12-09", AMS), "yesterday");
        // Across the clock change at the end of March.
        eq(2, Schedule.daysBetween(at(2027, 3, 27, 23, 30), "2027-03-29", AMS), "over a clock change");
        eq("2026-12-11", Schedule.day("2026-12-11", AMS), "all-day start");
        eq("2026-12-11", Schedule.day("2026-12-10T23:30:00Z", AMS), "UTC late evening is tomorrow here");
        eq("Fri 11 Dec", Schedule.date("2026-12-11", AMS, Locale.UK), "date text");
        // Java and Android differ on the dot after an abbreviated month.
        check(Schedule.date("2026-12-11", AMS, new Locale("nl", "NL")).startsWith("vr 11 dec"), "date in Dutch");
        eq("Paper & PBD", Schedule.join(Arrays.asList("Paper", "PBD")), "two");
        eq("Organic, Paper & PBD", Schedule.join(Arrays.asList("Organic", "Paper", "PBD")), "three");
    }

    static void matching() {
        List<Schedule.Type> t = defaults();
        eq("Organic", Schedule.match("GFT", t).name, "case does not matter");
        eq("PBD", Schedule.match("PMD/Plastic", t).name, "second word");
        check(Schedule.match("Kerstbomen", t).catchAll(), "catch-all");
        check(Schedule.match("Kerstbomen", Schedule.types(Collections.singletonList(row("Paper", "papier", "mdi:newspaper", "#2196F3")))) == null,
            "nothing without a catch-all");
    }

    static void pickups() {
        long now = at(2026, 12, 10, 8, 47);
        List<Schedule.Event> events = Schedule.events(response(), "calendar.afval", AMS);
        eq(9, events.size(), "all events read");
        List<Map<String, Object>> p = Schedule.pickups(events, defaults(), now, AMS, Locale.UK, 14, 10, false);
        eq(5, p.size(), "five pickup days within 14 days");

        Map<String, Object> today = p.get(0);
        eq("Today", today.get("day"), "today before 10:00");
        eq("Paper", today.get("label"), "paper");
        eq("mdi:newspaper", today.get("icon"), "icon");
        eq("#2196F3", today.get("color"), "color");

        Map<String, Object> tomorrow = p.get(1);
        eq("Tomorrow", tomorrow.get("day"), "tomorrow");
        eq("Organic", tomorrow.get("label"), "one type though two events");
        eq(1, ((List<?>) tomorrow.get("items")).size(), "same type once");

        Map<String, Object> both = p.get(2);
        eq("In 5 days", both.get("day"), "counter");
        eq("Tue 15 Dec", both.get("date"), "date");
        eq("PBD & General waste", both.get("label"), "two types, in the settings' order");
        eq(2, ((List<?>) both.get("items")).size(), "two discs");

        Map<String, Object> other = p.get(3);
        eq("Kerstbomen", other.get("label"), "catch-all takes the title");
        eq("mdi:dump-truck", other.get("icon"), "catch-all icon");
        eq("Organic & Paper", p.get(4).get("label"), "every pickup, the second round too");

        // trash-card's event grouping: each type's next pickup only.
        List<Map<String, Object>> next = Schedule.pickups(events, defaults(), now, AMS, Locale.UK, 14, 10, true);
        eq(4, next.size(), "the second round of Organic and Paper is left out");
        eq("Paper", next.get(0).get("label"), "paper today");
        eq("Organic", next.get(1).get("label"), "organic tomorrow");
        eq("PBD & General waste", next.get(2).get("label"), "same day, still one pill");
        eq("Kerstbomen", next.get(3).get("label"), "each title of the catch-all counts as its own type");

        // Shuffled events read the same.
        List<Schedule.Event> shuffled = new ArrayList<>(events);
        Collections.reverse(shuffled);
        eq(next, Schedule.pickups(shuffled, defaults(), now, AMS, Locale.UK, 14, 10, true), "order of the events");
    }

    static void hideHour() {
        List<Schedule.Event> events = Schedule.events(response(), "calendar.afval", AMS);
        List<Map<String, Object>> after = Schedule.pickups(events, defaults(), at(2026, 12, 10, 10, 0), AMS, Locale.UK, 14, 10, false);
        eq("Tomorrow", after.get(0).get("day"), "today's pickup goes at 10:00");
        List<Map<String, Object>> nextAfter = Schedule.pickups(events, defaults(), at(2026, 12, 10, 10, 0), AMS, Locale.UK, 14, 10, true);
        eq("Paper", nextAfter.get(nextAfter.size() - 1).get("label"), "then paper's next pickup takes its place");
        eq("In 14 days", nextAfter.get(nextAfter.size() - 1).get("day"), "on the 24th");
        List<Map<String, Object>> never = Schedule.pickups(events, defaults(), at(2026, 12, 10, 22, 0), AMS, Locale.UK, 14, 24, true);
        eq("Today", never.get(0).get("day"), "24 keeps it all day");
        List<Map<String, Object>> shortWindow = Schedule.pickups(events, defaults(), at(2026, 12, 10, 8, 0), AMS, Locale.UK, 1, 10, true);
        eq(2, shortWindow.size(), "one day ahead: today and tomorrow");
        List<Map<String, Object>> week = Schedule.pickups(events, defaults(), at(2026, 12, 10, 8, 0), AMS, Locale.UK, 7, 10, true);
        eq(3, week.size(), "seven days ahead takes the 15th, not the 18th");
    }

    @SuppressWarnings("unchecked")
    static void hub() throws Exception {
        FakeHost host = new FakeHost();
        Hub hub = new Hub(host);
        hub.fixedNow = at(2026, 12, 10, 8, 47);
        Map<String, Object> settings = new HashMap<>();
        settings.put("calendar", "calendar.afval");
        settings.put("days", 14);
        settings.put("hideAfter", 10);
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(row("Paper", "papier", "mdi:newspaper", "#2196F3"));
        settings.put("types", rows);
        hub.start(settings);
        hub.drain();
        eq(Collections.singletonList("ha.entity.calendar.afval"), host.subscribed, "follows the calendar");
        eq(1, host.calls.size(), "asks for the events");
        Map<String, Object> m = host.calls.get(0);
        eq("call_service", m.get("type"), "a service call");
        eq("get_events", m.get("service"), "calendar.get_events");
        eq(Boolean.TRUE, m.get("return_response"), "with its response");
        eq(Collections.singletonMap("entity_id", "calendar.afval"), m.get("target"), "for the calendar");
        Map<?, ?> data = (Map<?, ?>) m.get("service_data");
        eq("2026-12-10T00:00:00+01:00", data.get("start_date_time"), "from today's start");
        eq("2026-12-25T00:00:00+01:00", data.get("end_date_time"), "to the end of the 14th day");

        host.callbacks.get(0).onResult(true, response(), null);
        hub.drain();
        Map<String, Object> card = host.lastData();
        eq(Boolean.TRUE, card.get("ready"), "ready");
        List<Map<String, Object>> pickups = (List<Map<String, Object>>) card.get("pickups");
        eq("Paper", pickups.get(0).get("label"), "next pickup");
        // Only Paper is set up here: the rest show under their own titles.
        eq(5, pickups.size(), "every pickup day");
        eq(4, ((List<?>) card.get("next")).size(), "each type's next: not the 24th, when all come again");
        check(host.status.startsWith("Next: Paper, today"), "status: " + host.status);
        int published = host.published.size();

        // The same data is not published again.
        hub.execute("refresh");
        hub.drain();
        host.callbacks.get(1).onResult(true, response(), null);
        hub.drain();
        eq(published, host.published.size(), "nothing new, nothing published");

        // A change to the calendar reads it again, after a moment.
        hub.onEvent("ks.ha.entity.calendar.afval", new HashMap<>());
        hub.drain();
        eq(2, host.calls.size(), "not at once");

        // Errors reach the card.
        hub.execute("refresh");
        hub.drain();
        host.callbacks.get(2).onResult(false, null, "service_validation_error: Entity calendar.afval not found");
        hub.drain();
        eq("calendar.afval was not found in Home Assistant", host.lastData().get("error"), "missing calendar");

        // A new calendar: follow it instead.
        settings.put("calendar", "calendar.trash");
        hub.configure(settings);
        hub.drain();
        eq(Collections.singletonList("ha.entity.calendar.trash"), host.subscribed, "follows the new calendar");
        hub.stop();
    }

    // Helpers.

    static Map<String, Object> row(String name, String match, String icon, String color) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("name", name);
        r.put("match", match);
        r.put("icon", icon);
        r.put("color", color);
        return r;
    }

    static Map<String, Object> event(String start, String summary) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("start", start);
        e.put("end", start);
        e.put("summary", summary);
        e.put("description", "");
        return e;
    }

    static long at(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance(AMS);
        c.clear();
        c.set(y, mo - 1, d, h, mi);
        return c.getTimeInMillis();
    }

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }

    static void eq(Object expected, Object actual, String what) {
        boolean same = expected == null ? actual == null : expected.equals(actual)
            || (expected instanceof Number && actual instanceof Number
                && ((Number) expected).doubleValue() == ((Number) actual).doubleValue());
        if (!same) throw new AssertionError(what + ": expected " + expected + " but was " + actual);
        checks++;
    }

    static final class FakeHost implements PluginHost {
        final List<String> subscribed = new ArrayList<>();
        final List<Map<String, Object>> calls = new ArrayList<>();
        final List<CommandCallback> callbacks = new ArrayList<>();
        final List<Map<String, Object>> published = new ArrayList<>();
        String status = "";

        Map<String, Object> lastData() { return published.get(published.size() - 1); }

        @Override public synchronized void subscribe(String event) { subscribed.add(event); }
        @Override public synchronized void unsubscribe(String event) { subscribed.remove(event); }
        @Override public synchronized void haCall(Map<String, Object> message, CommandCallback callback) {
            calls.add(message);
            callbacks.add(callback);
        }
        @Override public synchronized void publishCardData(String key, Map<String, Object> data) {
            if (!"trash".equals(key)) throw new AssertionError("data key " + key);
            published.add(data);
        }
        @Override public void status(String message, boolean error) { status = message; }
        @Override public void showWindow(String title, String message, String buttonLabel) { }
        @Override public void hideWindow() { }
        @Override public void log(String message) { System.out.println("log: " + message); }
    }
}
