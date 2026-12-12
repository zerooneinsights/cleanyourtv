package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

public class SubscriptionsWindowTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 22);

    private static Subscriptions.Item manual(String name, LocalDate expires) {
        Subscriptions.Item it = new Subscriptions.Item();
        it.name = name;
        it.expires = expires;
        return it;
    }

    private static Announcements.Item announcement(String id, LocalDate... dates) {
        Announcements.Item a = new Announcements.Item();
        a.id = id;
        a.title = "Notice " + id;
        a.received = TODAY;
        a.eventDates = new ArrayList<>(Arrays.asList(dates));
        return a;
    }

    @Test
    public void expiredAndUpToTwoDaysAreDue() {
        List<Subscriptions.Item> items = Arrays.asList(
                manual("today", TODAY), manual("in2", TODAY.plusDays(2)),
                manual("in3", TODAY.plusDays(3)), manual("yesterday", TODAY.minusDays(1)));
        List<Subscriptions.Item> shown = Subscriptions.visible(items, TODAY);
        assertEquals(Arrays.asList("yesterday", "today", "in2"),
                Arrays.asList(shown.get(0).name, shown.get(1).name, shown.get(2).name));
        assertEquals(3, shown.size());
    }

    @Test
    public void expiredSubscriptionStaysOnTheCard() {
        List<Upcoming.Entry> e = Upcoming.build(Collections.emptyList(),
                Arrays.asList(manual("Jio", TODAY.minusDays(3)), manual("Netflix", TODAY.minusDays(1))), TODAY);
        assertEquals(2, e.size());
        assertEquals(Upcoming.EXPIRED, e.get(0).badge);
        assertEquals("Jio · expired 3 days ago", e.get(0).text);
        assertEquals("Netflix · expired yesterday", e.get(1).text);
    }

    @Test
    public void theWindowsAreConstants() {
        assertEquals(2, Subscriptions.DUE_WINDOW_DAYS);
        assertEquals(5, Subscriptions.RED_ALERT_DAYS);
    }

    @Test
    public void iconRedWithinFiveDaysAndWhileExpired() {
        assertTrue(Subscriptions.expiringWithin(Collections.singletonList(manual("a", TODAY.plusDays(5))), TODAY, 5));
        assertTrue(Subscriptions.expiringWithin(Collections.singletonList(manual("a", TODAY)), TODAY, 5));
        assertFalse(Subscriptions.expiringWithin(Collections.singletonList(manual("a", TODAY.plusDays(6))), TODAY, 5));
        // Expired and not renewed: still red, however long ago.
        assertTrue(Subscriptions.expiringWithin(Collections.singletonList(manual("a", TODAY.minusDays(1))), TODAY, 5));
        assertTrue(Subscriptions.expiringWithin(Collections.singletonList(manual("a", TODAY.minusDays(40))), TODAY, 5));
    }

    @Test
    public void datedAnnouncementBecomesOneEntry() {
        List<Subscriptions.Item> out = Subscriptions.syncAnnouncements(new ArrayList<>(),
                Collections.singletonList(announcement("m1", TODAY.plusDays(1), TODAY.plusDays(2))), TODAY);
        assertEquals(1, out.size());
        Subscriptions.Item it = out.get(0);
        assertEquals(Subscriptions.ANNOUNCEMENT, it.type);
        assertEquals("m1", it.sourceId);
        assertEquals("Notice m1", it.name);
        assertEquals(TODAY.plusDays(2), it.expires);                 // its latest event date
        assertEquals(Arrays.asList(TODAY.plusDays(1), TODAY.plusDays(2)), it.eventDates);
    }

    @Test
    public void reprocessingDoesNotDuplicate() {
        List<Announcements.Item> anns = Collections.singletonList(announcement("m1", TODAY.plusDays(2)));
        List<Subscriptions.Item> once = Subscriptions.syncAnnouncements(new ArrayList<>(), anns, TODAY);
        List<Subscriptions.Item> twice = Subscriptions.syncAnnouncements(once, anns, TODAY);
        assertEquals(1, twice.size());
    }

    @Test
    public void manualEntriesAreNeverTouched() {
        Subscriptions.Item netflix = manual("Netflix", TODAY.plusDays(30));
        List<Subscriptions.Item> out = Subscriptions.syncAnnouncements(new ArrayList<>(Collections.singletonList(netflix)),
                Collections.singletonList(announcement("m1", TODAY.plusDays(2))), TODAY);
        assertEquals(2, out.size());
        assertTrue(out.contains(netflix));
        // With the announcement gone, only the manual one stays, untouched.
        List<Subscriptions.Item> after = Subscriptions.syncAnnouncements(out, Collections.emptyList(), TODAY);
        assertEquals(Collections.singletonList(netflix), after);
    }

    @Test
    public void entryRemovedOnceItsLastDatePasses() {
        List<Subscriptions.Item> out = Subscriptions.syncAnnouncements(new ArrayList<>(),
                Collections.singletonList(announcement("m1", TODAY.plusDays(1))), TODAY);
        // Two days on, the announcement's only date is past.
        List<Subscriptions.Item> later = Subscriptions.syncAnnouncements(out,
                Collections.singletonList(announcement("m1", TODAY.plusDays(1))), TODAY.plusDays(2));
        assertTrue(later.isEmpty());
    }

    @Test
    public void upcomingShowsEventsWithinThreeDaysAndDueSubscriptions() {
        Announcements.Item water = announcement("m1", TODAY.plusDays(1), TODAY.plusDays(2));
        water.received = TODAY.minusDays(2);
        List<Subscriptions.Item> subs = Subscriptions.syncAnnouncements(
                new ArrayList<>(Collections.singletonList(manual("Jio", TODAY.plusDays(2)))),
                Collections.singletonList(water), TODAY);
        List<Upcoming.Entry> e = Upcoming.build(Collections.singletonList(water), subs, TODAY);
        assertEquals(2, e.size());
        assertEquals(Upcoming.EVENT, e.get(0).badge);
        assertEquals("Notice m1 · " + Announcements.eventDay(TODAY.plusDays(1)) + " · tomorrow", e.get(0).text);
        assertEquals(Upcoming.DUE, e.get(1).badge);
        // Further out than three days: no event entry yet.
        Announcements.Item far = announcement("m2", TODAY.plusDays(5));
        far.received = TODAY.minusDays(1);
        List<Subscriptions.Item> farSubs = Subscriptions.syncAnnouncements(new ArrayList<>(),
                Collections.singletonList(far), TODAY);
        assertTrue(Upcoming.build(Collections.singletonList(far), farSubs, TODAY).isEmpty());
    }
}
