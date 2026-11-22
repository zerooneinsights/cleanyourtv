package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

public class AnnouncementDatesTest {

    private static final LocalDate RECEIVED = LocalDate.of(2026, 11, 20);

    private static List<LocalDate> parse(String body) {
        return AnnouncementDates.parse(body, RECEIVED);
    }

    private static LocalDate nov(int day) {
        return LocalDate.of(2026, 11, day);
    }

    @Test
    public void fullDateWithOrdinal() {
        assertEquals(Collections.singletonList(LocalDate.of(2026, 1, 26)), parse("SGM on 26th January 2026 at 6 PM."));
    }

    @Test
    public void wrongOrdinal() {
        assertEquals(Collections.singletonList(nov(23)), parse("Cleaning on 23th Nov 2026."));
    }

    @Test
    public void bracketsAndExtraSpaces() {
        assertEquals(Collections.singletonList(nov(24)), parse("Tuesday [24th Nov 2026 ]"));
    }

    @Test
    public void weekdayAndBrackets() {
        assertEquals(Collections.singletonList(nov(23)), parse("Monday [23th Nov 2026] only"));
    }

    @Test
    public void noYearTakesTheReceivedYear() {
        assertEquals(Collections.singletonList(nov(23)), parse("Water off on 23 Nov."));
    }

    @Test
    public void noYearAlreadyPastTakesTheNextYear() {
        assertEquals(Collections.singletonList(LocalDate.of(2027, 11, 15)), parse("Meeting on 15 Nov."));
        assertEquals(Collections.singletonList(LocalDate.of(2027, 1, 5)), parse("Next on 5th Jan."));
    }

    @Test
    public void numericDatesAreDayFirst() {
        assertEquals(Collections.singletonList(nov(23)), parse("Date: 23/11/2026"));
        assertEquals(Collections.singletonList(nov(23)), parse("Date: 23-11-2026"));
        assertEquals(Collections.singletonList(nov(5)), parse("Date: 05/11/2026"));   // 5 Nov, not 11 May
    }

    @Test
    public void monthFirst() {
        assertEquals(Collections.singletonList(nov(23)), parse("Starting Nov 23, 2026."));
    }

    @Test
    public void rangeWithDash() {
        assertEquals(Arrays.asList(nov(23), nov(24)), parse("Tank cleaning 23–24 Nov 2026"));
        assertEquals(Arrays.asList(nov(23), nov(24)), parse("Tank cleaning 23-24 Nov 2026"));
    }

    @Test
    public void rangeWithTo() {
        assertEquals(Arrays.asList(nov(23), nov(24), nov(25)), parse("Lift work 23rd to 25th Nov"));
    }

    @Test
    public void duplicatesRemovedAndSorted() {
        assertEquals(Arrays.asList(nov(23), nov(24)),
                parse("On 24 Nov 2026 and on 23 Nov 2026. Again: 24th November 2026."));
    }

    @Test
    public void ignoresTheForwardedHeader() {
        String body = "----- Forwarded Message ----- From: X <support@apartmentadda.com> Sent: Sunday, November 15, "
                + "2026 at 04:25:45 PM GMT+5:30 Subject: Notice\n\nWork on 23 Nov 2026.";
        assertEquals(Collections.singletonList(nov(23)), parse(body));
    }

    @Test
    public void ignoresSignaturesFootersAndQuotedReplies() {
        String body = "Work on 23 Nov 2026.\n> Earlier: meeting on 30 Nov 2026\nRegards,\nSecretary\nUpdated 1 Dec 2026\n"
                + "You are receiving this email because you're a registered user, 2 Dec 2026";
        assertEquals(Collections.singletonList(nov(23)), parse(body));
    }

    @Test
    public void aYearAloneOrATimeIsNotADate() {
        assertTrue(parse("Please find attached the festival expenses").isEmpty());
        assertTrue(parse("between 10:00 AM to 7:00 PM").isEmpty());
    }

    @Test
    public void theWaterTankNotice() {
        String body = "Please note that, maintenance activity of cleaning all Water Tanks in the society is planned on:\n"
                + "·   Monday  [23th Nov 2026] and Tuesday [24th Nov 2026 ]\n"
                + "Due to this activity, water will NOT be available in Flats During following timings:\n"
                + "·    Monday [23th July 2026] between 10:00 AM to 7:00 PM.\n"
                + "·    Tuesday [24th July 2026] between 10:00 AM to 7:00 PM.\n"
                + "Kindly note & plan accordingly.";
        // The July lines are the notice's own typo: parsed as written, then dropped as past when stored.
        assertEquals(Arrays.asList(LocalDate.of(2026, 7, 23), LocalDate.of(2026, 7, 24), nov(23), nov(24)), parse(body));
    }
}
