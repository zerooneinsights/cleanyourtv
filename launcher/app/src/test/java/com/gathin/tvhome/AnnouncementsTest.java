package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

public class AnnouncementsTest {

    private static final String WATER_TANK_BODY = "Please note that, maintenance activity of cleaning all Water Tanks "
            + "in the society is planned on: Monday [23th Nov 2026] and Tuesday [24th Nov 2026 ] Due to this activity, "
            + "water will NOT be available in Flats During following timings: Monday [23th July 2026] between 10:00 AM "
            + "to 7:00 PM. Tuesday [24th July 2026] between 10:00 AM to 7:00 PM. Kindly note & plan accordingly.";

    private static LocalDate nov(int day) {
        return LocalDate.of(2026, 11, day);
    }

    private static Announcements.Item waterTank() {
        return Announcements.from("msg-1", "All Water Tanks cleaning works", WATER_TANK_BODY, nov(20), nov(20));
    }

    @Test
    public void waterTankKeepsOnlyFutureEventDates() {
        assertEquals(Arrays.asList(nov(23), nov(24)), waterTank().eventDates);
    }

    @Test
    public void waterTankShowsOnReceivedAndEventDaysOnly() {
        List<Announcements.Item> kept = Collections.singletonList(waterTank());
        for (int day : new int[]{20, 23, 24}) {
            List<Announcements.Item> stored = Announcements.cleanup(kept, nov(day));
            assertEquals("kept on " + day, 1, stored.size());
            assertTrue("shown on " + day, Announcements.showsOn(stored.get(0), nov(day)));
        }
        for (int day : new int[]{21, 22}) {
            List<Announcements.Item> stored = Announcements.cleanup(kept, nov(day));
            assertEquals("kept on " + day, 1, stored.size());
            assertFalse("not shown on " + day, Announcements.showsOn(stored.get(0), nov(day)));
        }
    }

    @Test
    public void waterTankDeletedOnThe25th() {
        assertTrue(Announcements.cleanup(Collections.singletonList(waterTank()), nov(25)).isEmpty());
        // Read again from the script on the 25th: still nothing left, so not kept.
        Announcements.Item again = Announcements.from("msg-1", "All Water Tanks cleaning works", WATER_TANK_BODY,
                nov(20), nov(25));
        assertTrue(Announcements.merge(Collections.emptyList(), Collections.singletonList(again), nov(25)).isEmpty());
    }

    @Test
    public void bannerWording() {
        Announcements.Item a = waterTank();
        assertEquals("All Water Tanks cleaning works · Mon 23 Nov · announced 20 Nov", Announcements.line(a, nov(23)));
        assertEquals("All Water Tanks cleaning works · announced today", Announcements.line(a, nov(20)));
    }

    @Test
    public void sgmWithAPastDateKeepsNoEventDatesAndShowsOnlyOnItsDay() {
        Announcements.Item sgm = Announcements.from("msg-2", "Special General Meeting",
                "The SGM will be held on 26 Jan 2026 in the clubhouse.", nov(22), nov(22));
        assertTrue(sgm.eventDates.isEmpty());
        assertTrue(Announcements.showsOn(sgm, nov(22)));
        assertFalse(Announcements.showsOn(sgm, nov(23)));
        assertTrue(Announcements.cleanup(Collections.singletonList(sgm), nov(23)).isEmpty());
    }

    @Test
    public void festivalExpensesShowOnlyOnTheReceivedDay() {
        Announcements.Item g = Announcements.from("msg-3", "Festival Expenses",
                "Please find attached the festival expenses", nov(22), nov(22));
        assertTrue(g.eventDates.isEmpty());
        assertTrue(Announcements.showsOn(g, nov(22)));
        assertFalse(Announcements.showsOn(g, nov(21)));
        assertFalse(Announcements.showsOn(g, nov(23)));
    }

    @Test
    public void eventDayItemsComeBeforeReceivedDayItems() {
        Announcements.Item received23 = Announcements.from("msg-4", "Received today", "No dates here.", nov(23), nov(23));
        List<Announcements.Item> shown = Announcements.showing(Arrays.asList(received23, waterTank()), nov(23));
        assertEquals(Arrays.asList("msg-1", "msg-4"), Arrays.asList(shown.get(0).id, shown.get(1).id));
    }

    @Test
    public void reprocessingDoesNotDuplicate() {
        List<Announcements.Item> once = Announcements.merge(Collections.emptyList(),
                Collections.singletonList(waterTank()), nov(20));
        List<Announcements.Item> twice = Announcements.merge(once, Collections.singletonList(waterTank()), nov(20));
        assertEquals(1, twice.size());
    }

    @Test
    public void datesAreWorkedOutInIndiaTime() {
        // 23:59 and 00:01 in India are 18:29 and 18:31 UTC the evening before.
        assertEquals(nov(22), Announcements.istDate(Instant.parse("2026-11-22T18:29:00Z").toEpochMilli()));
        assertEquals(nov(23), Announcements.istDate(Instant.parse("2026-11-22T18:31:00Z").toEpochMilli()));
    }
}
