package com.gathin.tvhome;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Society announcements the TV keeps (SharedPreferences "announcements"), each with the days it's about.
 *
 * An announcement is shown on the day it was received and on each of its event dates (found in its text by
 * AnnouncementDates); event dates before today are never kept, and once its received day is past and no event date is
 * left it's deleted. All dates are India time.
 */
final class Announcements {
    private Announcements() {
    }

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter EVENT_DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);

    static final class Item {
        String id = "";
        String title = "";
        LocalDate received;
        List<LocalDate> eventDates = new ArrayList<>();
    }

    /** Today in India. */
    static LocalDate today() {
        return LocalDate.now(IST);
    }

    /** The India date of a moment. */
    static LocalDate istDate(long epochMillis) {
        return Instant.ofEpochMilli(epochMillis).atZone(IST).toLocalDate();
    }

    /** A freshly read announcement, keeping only its event dates from today on. */
    static Item from(String id, String title, String body, LocalDate received, LocalDate today) {
        Item a = new Item();
        a.id = id == null ? "" : id;
        a.title = title == null ? "" : title.trim();
        a.received = received;
        for (LocalDate d : AnnouncementDates.parse(body, received)) if (!d.isBefore(today)) a.eventDates.add(d);
        return a;
    }

    /** {@code stored} with {@code incoming} merged in by id (the fresh copy wins), then cleaned up for today. */
    static List<Item> merge(List<Item> stored, List<Item> incoming, LocalDate today) {
        Map<String, Item> byId = new LinkedHashMap<>();
        for (Item a : stored) byId.put(a.id, a);
        for (Item a : incoming) byId.put(a.id, a);
        return cleanup(new ArrayList<>(byId.values()), today);
    }

    /**
     * Event dates before today dropped; an announcement whose received day is past and has no event date left
     * removed.
     */
    static List<Item> cleanup(List<Item> items, LocalDate today) {
        List<Item> kept = new ArrayList<>();
        for (Item a : items) {
            Item c = copy(a);
            c.eventDates.removeIf(d -> d.isBefore(today));
            if (c.received != null && c.received.isBefore(today) && c.eventDates.isEmpty()) continue;
            kept.add(c);
        }
        return kept;
    }

    /** Shown on {@code day}: its received day or one of its event dates. */
    static boolean showsOn(Item a, LocalDate day) {
        return day.equals(a.received) || a.eventDates.contains(day);
    }

    /** The announcements shown on {@code day}: those about that day first, then those received that day; soonest first. */
    static List<Item> showing(List<Item> items, LocalDate day) {
        List<Item> shown = new ArrayList<>();
        for (Item a : items) if (showsOn(a, day)) shown.add(a);
        shown.sort(Comparator.<Item>comparingInt(a -> a.eventDates.contains(day) ? 0 : 1)
                .thenComparing(a -> nextDate(a, day)));
        return shown;
    }

    /** Its next event date from {@code day} on, else its received date. */
    static LocalDate nextDate(Item a, LocalDate day) {
        for (LocalDate d : a.eventDates) if (!d.isBefore(day)) return d;
        return a.received == null ? day : a.received;
    }

    /**
     * The banner's words on {@code day}: "Title · Mon 23 Nov · announced 20 Nov" on an event day ("announced today"
     * when it came that day too), "Title · announced today" on the day it came.
     */
    static String line(Item a, LocalDate day) {
        String announced = day.equals(a.received) ? "announced today"
                : a.received == null ? "" : "announced " + DAY.format(a.received);
        if (a.eventDates.contains(day)) {
            return a.title + " · " + EVENT_DAY.format(day) + (announced.isEmpty() ? "" : " · " + announced);
        }
        return a.title + (announced.isEmpty() ? "" : " · " + announced);
    }

    static String eventDay(LocalDate d) {
        return EVENT_DAY.format(d);
    }

    private static Item copy(Item a) {
        Item c = new Item();
        c.id = a.id;
        c.title = a.title;
        c.received = a.received;
        c.eventDates = new ArrayList<>(a.eventDates);
        return c;
    }

    // ---- storage -------------------------------------------------------------------------------------------------

    static List<Item> load(Context ctx) {
        List<Item> items = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(ctx.getSharedPreferences("announcements", Context.MODE_PRIVATE)
                    .getString("items", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Item it = new Item();
                it.id = o.optString("id");
                it.title = o.optString("title");
                String r = o.optString("received");
                it.received = r.isEmpty() ? null : LocalDate.parse(r);
                JSONArray d = o.optJSONArray("dates");
                for (int j = 0; d != null && j < d.length(); j++) it.eventDates.add(LocalDate.parse(d.getString(j)));
                items.add(it);
            }
        } catch (Exception ignored) {
            // A damaged list reads as empty rather than taking Home down.
        }
        return items;
    }

    static void save(Context ctx, List<Item> items) {
        JSONArray a = new JSONArray();
        try {
            for (Item it : items) {
                JSONArray d = new JSONArray();
                for (LocalDate date : it.eventDates) d.put(date.toString());
                a.put(new JSONObject().put("id", it.id).put("title", it.title)
                        .put("received", it.received == null ? "" : it.received.toString()).put("dates", d));
            }
        } catch (Exception ignored) {
            return;
        }
        ctx.getSharedPreferences("announcements", Context.MODE_PRIVATE).edit().putString("items", a.toString()).apply();
    }
}
