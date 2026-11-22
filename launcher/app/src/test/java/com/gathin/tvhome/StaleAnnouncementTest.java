package com.gathin.tvhome;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;

import org.junit.Test;

public class StaleAnnouncementTest {

    private static long ist(int y, int m, int d) {
        return LocalDate.of(y, m, d).atStartOfDay(Announcements.IST).plusHours(10).toInstant().toEpochMilli();
    }

    private static final long NOW = ist(2026, 11, 22);

    @Test
    public void oldWithNothingAheadIsHidden() {
        assertTrue(NewsCard.stale(ist(2026, 8, 15), "AGM on 30 August 2026 at the clubhouse", NOW));
        assertTrue(NewsCard.stale(ist(2026, 9, 10), "Festival expenses for the year", NOW));
    }

    @Test
    public void yearlessPastDateIsNotTakenForNextYear() {
        assertTrue(NewsCard.stale(ist(2026, 9, 10), "Visarjan was held on 6 September", NOW));
    }

    @Test
    public void oldWithADateAheadStays() {
        assertFalse(NewsCard.stale(ist(2026, 11, 10), "Water tank cleaning on 23 and 24 November", NOW));
    }

    @Test
    public void recentStaysWhateverItsDates() {
        assertFalse(NewsCard.stale(ist(2026, 11, 18), "Thanks for joining Diwali", NOW));
    }
}
