package com.gathin.tvhome;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * What the one-line card above the calendar shows instead of the cricket score, most important first:
 *  1. ANNOUNCEMENT: announcements shown today (about today first, then those received today);
 *  2. EVENT: an announcement's event within the next EVENT_WINDOW_DAYS days (from its subscription entry);
 *  3. DUE: a manually added subscription expiring within Subscriptions.DUE_WINDOW_DAYS.
 * Each kind has its own badge so an event is never taken for a match. Empty: the card shows the score as before.
 */
final class Upcoming {
    private Upcoming() {
    }

    static final String ANNOUNCEMENT = "ANNOUNCEMENT";
    /** An announcement's event shows (EVENT) once it's within this many days. */
    static final int EVENT_WINDOW_DAYS = 3;
    static final String EVENT = "EVENT";
    static final String DUE = "DUE";
    /** A subscription you added that has expired and not been renewed. */
    static final String EXPIRED = "EXPIRED";

    static final class Entry {
        final String badge;
        /** The title, then details after " · ". */
        final String text;
        final LocalDate when;
        final int rank;

        Entry(String badge, String text, LocalDate when, int rank) {
            this.badge = badge;
            this.text = text;
            this.when = when;
            this.rank = rank;
        }
    }

    static List<Entry> build(List<Announcements.Item> announcements, List<Subscriptions.Item> subscriptions,
                             LocalDate today) {
        List<Entry> out = new ArrayList<>();
        List<String> shownToday = new ArrayList<>();
        for (Announcements.Item a : Announcements.showing(announcements, today)) {
            out.add(new Entry(ANNOUNCEMENT, Announcements.line(a, today), Announcements.nextDate(a, today),
                    a.eventDates.contains(today) ? 0 : 1));
            shownToday.add(a.id);
        }
        for (Subscriptions.Item it : subscriptions) {
            if (Subscriptions.ANNOUNCEMENT.equals(it.type)) {
                if (shownToday.contains(it.sourceId)) continue;          // already up there as today's announcement
                for (LocalDate d : it.eventDates) {
                    long in = ChronoUnit.DAYS.between(today, d);
                    if (in < 1 || in > EVENT_WINDOW_DAYS) continue;
                    out.add(new Entry(EVENT, it.name + " · " + Announcements.eventDay(d) + " · "
                            + (in == 1 ? "tomorrow" : "in " + in + " days"), d, 2));
                    break;                                                // its soonest date in the window
                }
            } else if (Subscriptions.inWindow(it, today)) {
                long in = ChronoUnit.DAYS.between(today, it.expires);
                String when = in < -1 ? "expired " + (-in) + " days ago" : in == -1 ? "expired yesterday"
                        : in == 0 ? "expires today" : in == 1 ? "tomorrow" : "in " + in + " days";
                out.add(new Entry(in < 0 ? EXPIRED : DUE, (it.name.isEmpty() ? "Subscription" : it.name) + " · " + when,
                        it.expires, 3));
            }
        }
        out.sort(Comparator.<Entry>comparingInt(e -> e.rank).thenComparing(e -> e.when));
        return out;
    }
}
