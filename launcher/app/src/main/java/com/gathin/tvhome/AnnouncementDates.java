package com.gathin.tvhome;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The dates a society announcement is about, from its text: "26th January 2026", "23th Nov 2026" (wrong ordinals
 * too), "[24th Nov 2026 ]", "Monday [23th Nov 2026]", "23 Nov", "23/11/2026", "23-11-2026", "Nov 23, 2026", and ranges
 * such as "23–24 Nov 2026" or "23rd to 25th Nov" (every day in them). Numbers are day first (Indian dd/mm). A date
 * without a year takes the year it was received in, or the next one when that would fall before it was received.
 * Signatures, footers, quoted replies and a forward's header are left out. Sorted, each date once.
 */
final class AnnouncementDates {
    private AnnouncementDates() {
    }

    private static final String MONTH = "(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?"
            + "|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\\.?";
    private static final String DAY = "(\\d{1,2})(?:st|nd|rd|th)?(?!\\d)";
    private static final String YEAR = "(?:,?\\s*(\\d{4}))?";
    private static final String TO = "\\s*(?:-|to|till|until|and|&)\\s*";

    // Ranges first, so "23-24 Nov" is one range rather than "24 Nov" alone; each match is blanked out once read.
    private static final Pattern DAY_RANGE = Pattern.compile(
            "\\b" + DAY + TO + DAY + "\\s+(?:of\\s+)?" + MONTH + "\\b" + YEAR, Pattern.CASE_INSENSITIVE);
    private static final Pattern MONTH_RANGE = Pattern.compile(
            "\\b" + MONTH + "\\s+" + DAY + TO + DAY + YEAR, Pattern.CASE_INSENSITIVE);
    private static final Pattern DAY_MONTH = Pattern.compile(
            "\\b" + DAY + "\\s+(?:of\\s+)?" + MONTH + "\\b" + YEAR, Pattern.CASE_INSENSITIVE);
    private static final Pattern MONTH_DAY = Pattern.compile(
            "\\b" + MONTH + "\\s+" + DAY + YEAR, Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMERIC = Pattern.compile(
            "(?<![\\d/.-])(\\d{1,2})[/.-](\\d{1,2})[/.-](\\d{4}|\\d{2})(?![\\d/.-])");

    /** Where the notice itself ends: a sign-off, a signature line, a quoted reply, an email footer. */
    private static final Pattern END = Pattern.compile(
            "(?im)^\\s*(?:--\\s*|__+\\s*|(?:best |warm |kind |with )?regards\\b.*|thanks?\\s*(?:&|and)\\s*regards\\b.*"
                    + "|yours (?:sincerely|truly|faithfully)\\b.*|sincerely\\b.*|sent from my\\b.*|on .{3,120} wrote:\\s*"
                    + "|carry your community in your pocket.*|you are receiving this email\\b.*|view announcement\\b.*"
                    + "|unsubscribe\\b.*)$");
    private static final Pattern FORWARD_HEADER = Pattern.compile(
            "(?is)-{2,}\\s*(?:forwarded message|original message)\\s*-{2,}.*?subject:[^\\n]*(?:\\n|$)");

    /** Every date in {@code body}, sorted and each once. */
    static List<LocalDate> parse(String body, LocalDate received) {
        String text = notice(body);
        TreeSet<LocalDate> found = new TreeSet<>();
        StringBuilder t = new StringBuilder(text);

        Matcher m = DAY_RANGE.matcher(t);
        while (m.find()) {
            addRange(found, num(m.group(1)), num(m.group(2)), month(m.group(3)), year(m.group(4)), received);
            blank(t, m.start(), m.end());
        }
        m = MONTH_RANGE.matcher(t);
        while (m.find()) {
            addRange(found, num(m.group(2)), num(m.group(3)), month(m.group(1)), year(m.group(4)), received);
            blank(t, m.start(), m.end());
        }
        m = DAY_MONTH.matcher(t);
        while (m.find()) {
            add(found, num(m.group(1)), month(m.group(2)), year(m.group(3)), received);
            blank(t, m.start(), m.end());
        }
        m = MONTH_DAY.matcher(t);
        while (m.find()) {
            add(found, num(m.group(2)), month(m.group(1)), year(m.group(3)), received);
            blank(t, m.start(), m.end());
        }
        m = NUMERIC.matcher(t);
        while (m.find()) {
            int y = num(m.group(3));
            if (y < 100) y += 2000;
            add(found, num(m.group(1)), num(m.group(2)), y, received);
        }
        return new ArrayList<>(found);
    }

    /** The announcement's own words: no forward header, no quoted lines, nothing from the first sign-off on. */
    static String notice(String body) {
        String text = body == null ? "" : body.replace("\r", "");
        text = FORWARD_HEADER.matcher(text).replaceFirst("\n");
        StringBuilder kept = new StringBuilder();
        for (String line : text.split("\n", -1)) {
            if (line.trim().startsWith(">")) continue;                     // a quoted reply
            kept.append(line).append('\n');
        }
        text = kept.toString();
        Matcher end = END.matcher(text);
        if (end.find()) text = text.substring(0, end.start());
        // Brackets, en and em dashes, and runs of spaces out of the way: "[24th Nov 2026 ]", "23–24 Nov".
        return text.replaceAll("[\\[\\](){}]", " ").replace('–', '-').replace('—', '-')
                .replaceAll("[ \\t\\u00a0]+", " ");
    }

    private static void addRange(TreeSet<LocalDate> into, int from, int to, int month, int year, LocalDate received) {
        if (from > to || to - from > 31) {                          // not a sensible range: keep both ends
            add(into, from, month, year, received);
            add(into, to, month, year, received);
            return;
        }
        for (int d = from; d <= to; d++) add(into, d, month, year, received);
    }

    private static void add(TreeSet<LocalDate> into, int day, int month, int year, LocalDate received) {
        if (month < 1 || month > 12 || day < 1 || day > 31) return;
        try {
            if (year > 0) {
                into.add(LocalDate.of(year, month, day));
            } else {
                // No year: the year it was received, or the next one if that's already behind it.
                LocalDate d = LocalDate.of(received.getYear(), month, day);
                if (d.isBefore(received)) d = d.plusYears(1);
                into.add(d);
            }
        } catch (RuntimeException ignored) {
            // 31 Nov and the like: not a date.
        }
    }

    private static void blank(StringBuilder t, int start, int end) {
        for (int i = start; i < end; i++) t.setCharAt(i, ' ');
    }

    private static int num(String s) {
        return s == null ? 0 : Integer.parseInt(s);
    }

    private static int year(String s) {
        return s == null ? 0 : Integer.parseInt(s);
    }

    private static int month(String name) {
        switch (name.toLowerCase(Locale.ROOT).substring(0, 3)) {
            case "jan": return 1;
            case "feb": return 2;
            case "mar": return 3;
            case "apr": return 4;
            case "may": return 5;
            case "jun": return 6;
            case "jul": return 7;
            case "aug": return 8;
            case "sep": return 9;
            case "oct": return 10;
            case "nov": return 11;
            case "dec": return 12;
            default: return 0;
        }
    }
}
