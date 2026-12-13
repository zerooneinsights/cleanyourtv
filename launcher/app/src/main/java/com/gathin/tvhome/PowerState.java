package com.gathin.tvhome;

/**
 * Whether the house is on mains or on the inverter, from a smart plug on a socket the inverter doesn't feed: with the
 * mains gone the plug drops off the Wi-Fi. One answer from it means mains. Only MISSES silent checks in a row, each
 * with the router still answering, mean inverter; with the router silent too it's the network, and nothing is said.
 */
final class PowerState {
    static final int UNKNOWN = 0, MAINS = 1, INVERTER = 2;
    static final int MISSES = 5;

    private int state = UNKNOWN;
    private int misses;
    private long firstMiss;
    /** When the current state began (ms); for the inverter, the first check the plug missed. */
    private long since;
    /** How long the last power cut lasted (ms); 0 before one has ended. */
    private long lastCut;

    /** Takes one check; true when the state changed. */
    boolean check(boolean plug, boolean router, long now) {
        if (plug) {
            misses = 0;
            if (state == MAINS) return false;
            if (state == INVERTER) lastCut = Math.max(0, now - since);
            state = MAINS;
            since = now;
            return true;
        }
        if (!router) {
            misses = 0;
            return false;
        }
        if (state == INVERTER) return false;
        if (misses++ == 0) firstMiss = now;
        if (misses < MISSES) return false;
        state = INVERTER;
        since = firstMiss;
        return true;
    }

    int state() {
        return state;
    }

    boolean missing() {
        return misses > 0;
    }

    long since() {
        return since;
    }

    long lastCut() {
        return lastCut;
    }

    /** "under a minute", "25 min", "2 h 5 min". */
    static String duration(long ms) {
        long min = ms / 60_000L;
        if (min < 1) return "under a minute";
        if (min < 60) return min + " min";
        return min / 60 + " h" + (min % 60 == 0 ? "" : " " + min % 60 + " min");
    }
}
