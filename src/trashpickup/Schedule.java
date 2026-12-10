// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Aivaras Aukselis
package trashpickup;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.TreeMap;

/**
 * The pickups from a calendar's events: each event's local day and waste type, grouped by day, with the texts the
 * card shows. Pure: no Android and no Home Assistant, so it runs in tests.
 */
final class Schedule {
    /** A waste type from the settings: words to look for in an event's title, and how it shows. */
    static final class Type {
        final String name, icon, color;
        final List<String> words;

        Type(String name, List<String> words, String icon, String color) {
            this.name = name;
            this.words = words;
            this.icon = icon;
            this.color = color;
        }

        boolean catchAll() { return words.isEmpty(); }
    }

    /** One event: its local day as yyyy-MM-dd and its title. */
    static final class Event {
        final String day, summary;

        Event(String day, String summary) {
            this.day = day;
            this.summary = summary;
        }
    }

    static final String FALLBACK_ICON = "mdi:trash-can-outline", FALLBACK_COLOR = "#9E9E9E";

    private Schedule() {}

    /** The types in the plugin's settings, in order. */
    static List<Type> types(Object rows) {
        List<Type> out = new ArrayList<>();
        if (!(rows instanceof List)) return out;
        for (Object o : (List<?>) rows) {
            if (!(o instanceof Map)) continue;
            Map<?, ?> r = (Map<?, ?>) o;
            List<String> words = new ArrayList<>();
            String match = Values.text(r.get("match"));
            if (match != null) {
                for (String w : match.split(",")) {
                    String t = w.trim().toLowerCase(Locale.ROOT);
                    if (!t.isEmpty()) words.add(t);
                }
            }
            String icon = Values.text(r.get("icon"));
            String color = Values.text(r.get("color"));
            out.add(new Type(Values.text(r.get("name")), words, icon != null ? icon : FALLBACK_ICON,
                color != null ? color : FALLBACK_COLOR));
        }
        return out;
    }

    /**
     * The events in a calendar.get_events response: {response: {calendar.x: {events: [{start, summary}]}}}. An
     * all-day event's start is a date, a timed one's a date and time, read in the kiosk's time zone.
     */
    static List<Event> events(Object result, String calendar, TimeZone zone) {
        List<Event> out = new ArrayList<>();
        Object response = result instanceof Map ? ((Map<?, ?>) result).get("response") : null;
        Object cal = response instanceof Map ? ((Map<?, ?>) response).get(calendar) : null;
        Object list = cal instanceof Map ? ((Map<?, ?>) cal).get("events") : null;
        if (!(list instanceof List)) return out;
        for (Object o : (List<?>) list) {
            if (!(o instanceof Map)) continue;
            Map<?, ?> e = (Map<?, ?>) o;
            String day = day(e.get("start"), zone);
            String summary = Values.text(e.get("summary"));
            if (day != null) out.add(new Event(day, summary == null ? "" : summary));
        }
        return out;
    }

    /** yyyy-MM-dd of a start that is a date, or a date and time in any offset, in the given zone. */
    static String day(Object start, TimeZone zone) {
        String s = Values.text(start);
        if (s == null) return null;
        if (s.matches("\\d{4}-\\d{2}-\\d{2}")) return s;
        double t = Values.iso(s);
        if (!Double.isFinite(t)) return null;
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        f.setTimeZone(zone);
        return f.format(new java.util.Date((long) t));
    }

    /** The type an event's title matches, in the order of the settings; else the first type without words. */
    static Type match(String summary, List<Type> types) {
        String s = summary.toLowerCase(Locale.ROOT);
        for (Type t : types) for (String w : t.words) if (s.contains(w)) return t;
        for (Type t : types) if (t.catchAll()) return t;
        return null;
    }

    /**
     * The pickups from today on, one per day, at most {@code days} days ahead. Today's goes once the clock passes
     * {@code hideAfter} (an hour, 24 for never). With {@code nextOfEach} only each type's next pickup counts, as
     * trash-card's event grouping: a type without words, or no type, counts each title as a type of its own.
     */
    static List<Map<String, Object>> pickups(List<Event> events, List<Type> types, long now, TimeZone zone,
                                             Locale locale, int days, int hideAfter, boolean nextOfEach) {
        Calendar c = Calendar.getInstance(zone);
        c.setTimeInMillis(now);
        int hour = c.get(Calendar.HOUR_OF_DAY);
        List<Event> sorted = new ArrayList<>(events);
        sorted.sort((a, b) -> a.day.compareTo(b.day));
        Set<String> seenTypes = new HashSet<>();
        TreeMap<String, List<Map<String, Object>>> byDay = new TreeMap<>();
        Map<Map<String, Object>, Integer> rank = new IdentityHashMap<>();
        for (Event e : sorted) {
            int ahead = daysBetween(now, e.day, zone);
            if (ahead < 0 || ahead > days) continue;
            if (ahead == 0 && hideAfter < 24 && hour >= hideAfter) continue;
            Type t = match(e.summary, types);
            String name = t != null && t.name != null ? t.name : e.summary.isEmpty() ? "Pickup" : capitalize(e.summary);
            String kind = t != null && !t.catchAll() ? "type:" + types.indexOf(t) : "title:" + name.toLowerCase(Locale.ROOT);
            if (nextOfEach && !seenTypes.add(kind)) continue;
            List<Map<String, Object>> items = byDay.computeIfAbsent(e.day, k -> new ArrayList<>());
            boolean seen = false;
            for (Map<String, Object> i : items) seen |= i.get("label").equals(name);
            if (seen) continue;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("label", name);
            item.put("icon", t != null ? t.icon : FALLBACK_ICON);
            item.put("color", t != null ? t.color : FALLBACK_COLOR);
            rank.put(item, t != null ? types.indexOf(t) : types.size());
            items.add(item);
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map.Entry<String, List<Map<String, Object>>> d : byDay.entrySet()) {
            List<Map<String, Object>> items = d.getValue();
            // The types' own order, as in the settings: the same pickup day always reads alike.
            items.sort((a, b) -> Integer.compare(rank.get(a), rank.get(b)));
            int ahead = daysBetween(now, d.getKey(), zone);
            Map<String, Object> g = new LinkedHashMap<>();
            g.put("key", d.getKey());
            g.put("days", ahead);
            g.put("day", ahead == 0 ? "Today" : ahead == 1 ? "Tomorrow" : "In " + ahead + " days");
            g.put("date", date(d.getKey(), zone, locale));
            List<String> labels = new ArrayList<>();
            for (Map<String, Object> i : items) labels.add((String) i.get("label"));
            g.put("label", join(labels));
            g.put("icon", items.get(0).get("icon"));
            g.put("color", items.get(0).get("color"));
            g.put("items", items);
            out.add(g);
        }
        return out;
    }

    /** Whole local days from now's day to a yyyy-MM-dd day. */
    static int daysBetween(long now, String day, TimeZone zone) {
        Calendar today = Calendar.getInstance(zone);
        today.setTimeInMillis(now);
        Calendar d = Calendar.getInstance(zone);
        d.clear();
        String[] p = day.split("-");
        d.set(Integer.parseInt(p[0]), Integer.parseInt(p[1]) - 1, Integer.parseInt(p[2]), 12, 0);
        Calendar t = Calendar.getInstance(zone);
        t.clear();
        t.set(today.get(Calendar.YEAR), today.get(Calendar.MONTH), today.get(Calendar.DAY_OF_MONTH), 12, 0);
        // Noon to noon: a day with a clock change is still one day.
        return (int) Math.round((d.getTimeInMillis() - t.getTimeInMillis()) / 86_400_000.0);
    }

    /** "Thu 11 Dec" in the kiosk's language. */
    static String date(String day, TimeZone zone, Locale locale) {
        String[] p = day.split("-");
        Calendar d = Calendar.getInstance(zone);
        d.clear();
        d.set(Integer.parseInt(p[0]), Integer.parseInt(p[1]) - 1, Integer.parseInt(p[2]), 12, 0);
        SimpleDateFormat f = new SimpleDateFormat("EEE d MMM", locale);
        f.setTimeZone(zone);
        return f.format(d.getTime());
    }

    /** "Paper", "Paper & PBD", "Organic, Paper & PBD". */
    static String join(List<String> labels) {
        if (labels.isEmpty()) return "";
        if (labels.size() == 1) return labels.get(0);
        return String.join(", ", labels.subList(0, labels.size() - 1)) + " & " + labels.get(labels.size() - 1);
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    static List<String> list(String... values) { return Collections.unmodifiableList(Arrays.asList(values)); }
}
