package com.gathin.tvhome;

import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * config.xml show_subscriptions: the owner's app subscriptions and when each one expires, kept on this TV only
 * (SharedPreferences "subscriptions"), edited in SubscriptionsActivity. Home's subscriptions card lists only those
 * expiring within DUE_WINDOW_DAYS. Dated society announcements are added here on their own (type "announcement",
 * one per announcement by its message id, expiring on its last event date); manually added ones are never touched.
 */
final class Subscriptions {
    static final int[] CYCLES = {0, 1, 3, 6, 12};   // renews every N months; 0 = not set
    private static final int MAX_ON_HOME = 20;
    private static final int DIM = 0x99FFFFFF;
    private static final int RED = 0xFFF87171;
    private static final int AMBER = 0xFFFBBF24;

    static final String MANUAL = "manual";
    static final String ANNOUNCEMENT = "announcement";

    static final class Item {
        String name = "";
        LocalDate expires = Announcements.today().plusMonths(1);
        int cycleMonths = 1;
        /** MANUAL (added on the TV) or ANNOUNCEMENT (from a society announcement, kept in step with it). */
        String type = MANUAL;
        /** An announcement's message id, so it's added once. */
        String sourceId = "";
        /** An announcement's event dates. */
        List<LocalDate> eventDates = new ArrayList<>();
    }

    /** The one-line card above the calendar shows a subscription (DUE) expiring within this many days. */
    static final int DUE_WINDOW_DAYS = 2;
    /** The subscriptions button turns red while one expires within this many days. */
    static final int RED_ALERT_DAYS = 5;

    private Subscriptions() {
    }

    static List<Item> load(Context ctx) {
        List<Item> items = new ArrayList<>();
        String raw = ctx.getSharedPreferences("subscriptions", Context.MODE_PRIVATE).getString("items", "[]");
        try {
            JSONArray a = new JSONArray(raw);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Item it = new Item();
                it.name = o.optString("name");
                it.expires = LocalDate.parse(o.getString("expires"));
                it.cycleMonths = o.optInt("cycle", 0);
                it.type = o.optString("type", MANUAL);
                it.sourceId = o.optString("source");
                JSONArray d = o.optJSONArray("dates");
                for (int j = 0; d != null && j < d.length(); j++) it.eventDates.add(LocalDate.parse(d.getString(j)));
                items.add(it);
            }
        } catch (Exception ignored) {
            // A damaged list reads as empty rather than taking Home down.
        }
        items.sort((x, y) -> x.expires.compareTo(y.expires));
        return items;
    }

    static void save(Context ctx, List<Item> items) {
        JSONArray a = new JSONArray();
        try {
            for (Item it : items) {
                JSONObject o = new JSONObject().put("name", it.name).put("expires", it.expires.toString())
                        .put("cycle", it.cycleMonths);
                if (!MANUAL.equals(it.type)) {
                    JSONArray d = new JSONArray();
                    for (LocalDate date : it.eventDates) d.put(date.toString());
                    o.put("type", it.type).put("source", it.sourceId).put("dates", d);
                }
                a.put(o);
            }
        } catch (Exception ignored) {
            return;
        }
        ctx.getSharedPreferences("subscriptions", Context.MODE_PRIVATE).edit().putString("items", a.toString()).apply();
    }

    /** Anything expiring within RED_ALERT_DAYS (the subscriptions button turns red). */
    static boolean dueSoon(Context ctx) {
        return expiringWithin(load(ctx), Announcements.today(), RED_ALERT_DAYS);
    }

    /** Some item expires between today and today + {@code days}, both included. */
    static boolean expiringWithin(List<Item> items, LocalDate today, int days) {
        for (Item it : items) {
            long d = ChronoUnit.DAYS.between(today, it.expires);
            if (d <= days && (d >= 0 || expiredCounts(it))) return true;
        }
        return false;
    }

    /**
     * A subscription you added keeps counting once it has expired (the button stays red, the one-line card keeps
     * saying so) until you renew or remove it; an announcement's entry simply goes once its dates are past.
     */
    private static boolean expiredCounts(Item it) {
        return !ANNOUNCEMENT.equals(it.type);
    }

    /** Expiring between today and today + DUE_WINDOW_DAYS, both included. */
    static boolean inWindow(Item it, LocalDate today) {
        long d = ChronoUnit.DAYS.between(today, it.expires);
        return d <= DUE_WINDOW_DAYS && (d >= 0 || expiredCounts(it));
    }

    /** Those in the DUE window and those expired (yours, not announcements'), oldest first; later ones left out. */
    static List<Item> visible(List<Item> items, LocalDate today) {
        List<Item> shown = new ArrayList<>();
        for (Item it : items) if (inWindow(it, today)) shown.add(it);
        shown.sort((x, y) -> x.expires.compareTo(y.expires));
        return shown;
    }

    /**
     * {@code items} with one ANNOUNCEMENT entry per announcement that still has an event date (created, or updated
     * in place by its message id: title, last event date as the expiry, all its dates), and the entries of
     * announcements gone or past removed. MANUAL entries are left exactly as they are.
     */
    static List<Item> syncAnnouncements(List<Item> items, List<Announcements.Item> announcements, LocalDate today) {
        List<Item> out = new ArrayList<>();
        java.util.Map<String, Announcements.Item> live = new java.util.LinkedHashMap<>();
        for (Announcements.Item a : announcements) {
            List<LocalDate> future = new ArrayList<>();
            for (LocalDate d : a.eventDates) if (!d.isBefore(today)) future.add(d);
            if (!future.isEmpty() && !a.id.isEmpty()) live.put(a.id, a);
        }
        java.util.Set<String> done = new java.util.HashSet<>();
        for (Item it : items) {
            if (!ANNOUNCEMENT.equals(it.type)) {
                out.add(it);                                     // manually added: never touched
                continue;
            }
            Announcements.Item a = live.get(it.sourceId);
            if (a == null || done.contains(it.sourceId)) continue;   // gone, past, or a duplicate
            out.add(fromAnnouncement(a, today));
            done.add(it.sourceId);
        }
        for (Announcements.Item a : live.values()) {
            if (!done.contains(a.id)) out.add(fromAnnouncement(a, today));
        }
        return out;
    }

    private static Item fromAnnouncement(Announcements.Item a, LocalDate today) {
        Item it = new Item();
        it.type = ANNOUNCEMENT;
        it.sourceId = a.id;
        it.name = a.title;
        it.cycleMonths = 0;
        for (LocalDate d : a.eventDates) if (!d.isBefore(today)) it.eventDates.add(d);
        it.expires = it.eventDates.get(it.eventDates.size() - 1);
        return it;
    }

    static long daysLeft(Item it) {
        return ChronoUnit.DAYS.between(Announcements.today(), it.expires);
    }

    /** "Today", "Tomorrow", "in 12 days", "Expired yesterday", "Expired 3 days ago". */
    static String describe(Item it) {
        long d = daysLeft(it);
        if (d == 0) return "Expires today";
        if (d == 1) return "Tomorrow";
        if (d > 1) return "in " + d + " days";
        if (d == -1) return "Expired yesterday";
        return "Expired " + (-d) + " days ago";
    }

    static int colour(Item it) {
        long d = daysLeft(it);
        return d <= 3 ? RED : d <= 7 ? AMBER : 0xE6FFFFFF;
    }

    static String cycleLabel(int months) {
        if (months == 0) return "Not set";
        if (months == 1) return "Every month";
        if (months == 12) return "Every year";
        return "Every " + months + " months";
    }

    /** Home's card text: a heading, then every subscription, soonest first, as "Netflix   in 12 days · 15 Nov". */
    static CharSequence card(Context ctx) {
        List<Item> items = load(ctx);
        SpannableStringBuilder s = new SpannableStringBuilder();
        int start = s.length();
        s.append("SUBSCRIPTIONS");
        s.setSpan(new ForegroundColorSpan(DIM), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new RelativeSizeSpan(0.8f), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (items.isEmpty()) {
            start = s.length();
            s.append("\nNone yet. Press OK to add one.");
            s.setSpan(new ForegroundColorSpan(DIM), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            return s;
        }
        DateTimeFormatter date = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault());
        for (int i = 0; i < Math.min(items.size(), MAX_ON_HOME); i++) {
            Item it = items.get(i);
            s.append('\n').append(it.name).append("   ");
            start = s.length();
            s.append(describe(it));
            s.setSpan(new ForegroundColorSpan(colour(it)), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            start = s.length();
            s.append(" · ").append(date.format(it.expires));
            s.setSpan(new ForegroundColorSpan(DIM), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (items.size() > MAX_ON_HOME) {
            start = s.length();
            s.append("\n+").append(String.valueOf(items.size() - MAX_ON_HOME)).append(" more");
            s.setSpan(new ForegroundColorSpan(DIM), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return s;
    }
}
