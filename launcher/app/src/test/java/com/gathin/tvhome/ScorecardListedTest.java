package com.gathin.tvhome;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;

import org.junit.Test;

public class ScorecardListedTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 22);

    @Test
    public void liveIsListed() {
        assertTrue(CricketScorecard.listed("in", "2026-11-18T22:00:00Z", "", TODAY));
    }

    @Test
    public void finishedTestSeenLiveTodayStaysUntilMidnight() {
        assertTrue(CricketScorecard.listed("post", "2026-11-18T22:00:00Z", "2026-11-22", TODAY));
        assertFalse(CricketScorecard.listed("post", "2026-11-18T22:00:00Z", "2026-11-22", TODAY.plusDays(1)));
    }

    @Test
    public void finishedGameThatStartedTodayIsListed() {
        // 06:00 UTC is 11:30 in India, the same day.
        assertTrue(CricketScorecard.listed("post", "2026-11-22T06:00:00Z", "", TODAY));
        // 20:00 UTC on the 21st is 01:30 on the 22nd in India: today.
        assertTrue(CricketScorecard.listed("post", "2026-11-21T20:00:00Z", "", TODAY));
        assertFalse(CricketScorecard.listed("post", "2026-11-21T06:00:00Z", "", TODAY));
    }

    @Test
    public void upcomingIsNotListed() {
        assertFalse(CricketScorecard.listed("pre", "2026-11-22T14:30:00Z", "", TODAY));
    }
}
