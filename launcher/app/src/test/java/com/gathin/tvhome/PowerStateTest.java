package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PowerStateTest {

    /** {@code n} silent checks with the router there, 5 s apart from {@code at}; whether the last one changed it. */
    private static boolean miss(PowerState p, int n, long at) {
        boolean changed = false;
        for (int i = 0; i < n; i++) changed = p.check(false, true, at + i * 5_000L);
        return changed;
    }

    @Test
    public void oneAnswerMeansMains() {
        PowerState p = new PowerState();
        assertEquals(PowerState.UNKNOWN, p.state());
        assertTrue(p.check(true, true, 1_000));
        assertEquals(PowerState.MAINS, p.state());
        assertFalse(p.check(true, true, 6_000));
    }

    @Test
    public void aFewMissesAreNotAPowerCut() {
        PowerState p = new PowerState();
        p.check(true, true, 0);
        assertFalse(miss(p, PowerState.MISSES - 1, 5_000));
        p.check(true, true, 60_000);
        assertFalse(miss(p, PowerState.MISSES - 1, 65_000));
        assertEquals(PowerState.MAINS, p.state());
    }

    @Test
    public void powerCutCountsFromTheFirstMiss() {
        PowerState p = new PowerState();
        p.check(true, true, 0);
        assertTrue(miss(p, PowerState.MISSES, 10_000));
        assertEquals(PowerState.INVERTER, p.state());
        assertEquals(10_000, p.since());
        assertTrue(p.check(true, true, 10_000 + 25 * 60_000L));
        assertEquals(PowerState.MAINS, p.state());
        assertEquals(25 * 60_000L, p.lastCut());
    }

    @Test
    public void silentRouterSaysNothing() {
        PowerState p = new PowerState();
        p.check(true, true, 0);
        for (int i = 0; i < 50; i++) assertFalse(p.check(false, false, i * 5_000L));
        assertEquals(PowerState.MAINS, p.state());
        // And the misses before the router went don't add up with those after.
        miss(p, PowerState.MISSES - 1, 300_000);
        p.check(false, false, 330_000);
        assertFalse(miss(p, PowerState.MISSES - 1, 340_000));
    }

    @Test
    public void durations() {
        assertEquals("under a minute", PowerState.duration(40_000));
        assertEquals("25 min", PowerState.duration(25 * 60_000L));
        assertEquals("2 h", PowerState.duration(120 * 60_000L));
        assertEquals("2 h 5 min", PowerState.duration(125 * 60_000L));
    }
}
