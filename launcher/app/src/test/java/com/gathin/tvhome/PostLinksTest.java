package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PostLinksTest {

    @Test
    public void digestTrackingLinkRemoved() {
        assertEquals("Parking notice — Please keep the visitor bays free this weekend.",
                NewsCard.withoutLinks("Parking notice — <https://digest.example.com/redirect.php"
                        + "?module=forum&target_id=1&id=2> Please keep the visitor bays free this weekend."));
    }

    @Test
    public void bareLinkAndDanglingDashRemoved() {
        assertEquals("Water tank cleaning", NewsCard.withoutLinks("Water tank cleaning — https://digest.example.com/x?y=1"));
    }

    @Test
    public void plainTextUntouched() {
        assertEquals("Lift maintenance — Lift B is closed on Sunday.",
                NewsCard.withoutLinks("Lift maintenance — Lift B is closed on Sunday."));
    }
}
