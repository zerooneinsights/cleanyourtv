package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.HandlerThread;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The detailed cricket scorecard Home drops down from the top bar's scorecard button, laid out like the news card:
 * a tab per match ("NZ vs IND", "WI vs AUS") and, under it, a tab per innings ("1st Inn · NZ", "2nd Inn · IND").
 * Left / Right move along the tab row in focus; Down goes from the match tabs to the innings tabs, Up back again.
 *
 * Matches: those live now, then finished ones until midnight (India time) of the day they ended, so a scorecard stays
 * up for the rest of that day. Only men's internationals (Tests, ODIs, T20Is) and followed teams and leagues
 * (cricket_teams / cricket_leagues), so the many domestic games don't crowd the tabs. From ESPN's public scoreboard
 * and match summary; refreshed every 30 s while open.
 */
final class CricketScorecard {
    private static final String FEED =
            "https://site.web.api.espn.com/apis/v2/scoreboard/header?sport=cricket&lang=en&region=in";
    private static final String SUMMARY = "https://site.web.api.espn.com/apis/site/v2/sports/cricket/%s/summary?event=%s";
    private static final long REFRESH_MS = 30_000L;
    private static final int DIM = 0x99FFFFFF;
    private static final int TEXT = 0xF2FFFFFF;
    private static final int LIVE = 0xFFF87171;
    private static final int ACCENT = 0xFF60A5FA;
    // Column widths in dp: name, dismissal, then the figures.
    private static final int[] BAT = {130, 180, 34, 34, 28, 28, 46};
    private static final int[] BOWL = {130, 40, 30, 34, 30, 46};
    /** ESPN's international classes for men's Tests, ODIs and T20Is. */
    private static final List<String> MENS_INTERNATIONAL = Arrays.asList("1", "2", "3");

    private final LinearLayout card;
    private final Handler main;
    private final List<String> teams;
    private final List<String> leagues;
    private final float density;
    private final SharedPreferences seen;
    private Typeface regular, medium;
    private HandlerThread thread;
    private volatile Handler bg;

    /** India's matches: their tabs in blue (the scorecard button turns blue while India plays). */
    private static final int INDIA = 0xFF60A5FA;
    private static final int INDIA_DARK = 0xFF1D4ED8;

    /** Any India side: "India", "India A", "India Women", "India Under-19". */
    static boolean isIndia(String team) {
        return team != null && (team.equals("India") || team.startsWith("India "));
    }

    /** One match: its tab, header and totals; the innings arrive with its summary. */
    private static final class Match {
        String id, leagueId, tab, title, state, note;
        boolean india;
        final List<String[]> totals = new ArrayList<>();     // {team, score}
    }

    /** One innings: who batted, their batting and the bowling against it. */
    private static final class Innings {
        int period;
        String team, teamShort;
        final List<String[]> batting = new ArrayList<>();    // {name, dismissal, R, B, 4s, 6s, SR}
        final List<String[]> bowling = new ArrayList<>();    // {name, O, M, R, W, Econ}
    }

    // Main thread only.
    private List<Match> matches;                              // null until the first read; empty with none to show
    private boolean failed;
    private final Map<String, List<Innings>> innings = new HashMap<>();
    private final Map<String, Integer> chosenInnings = new HashMap<>();
    private String chosenMatch;
    /** Which tab row has focus: 0 the matches, 1 the innings. */
    private int row;
    /** The tabs stay put at the top; the scores under them scroll. Built on the first open. */
    private LinearLayout tabsBox, body;
    private ScrollView scroll;
    /** The next draw starts the scores at the top (another match or innings was chosen). */
    private boolean toTop;

    private void frame() {
        if (scroll != null) return;
        card.removeAllViews();
        Context ctx = card.getContext();
        tabsBox = new LinearLayout(ctx);
        tabsBox.setOrientation(LinearLayout.VERTICAL);
        card.addView(tabsBox, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        scroll = new ScrollView(ctx);
        scroll.setFocusable(false);
        scroll.setDescendantFocusability(android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setFillViewport(false);
        body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body, new ScrollView.LayoutParams(ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));
        card.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    /** Scrolls the scores by most of a screen; false when already at that end. */
    private boolean scrollBy(int direction) {
        if (scroll == null || !scroll.canScrollVertically(direction)) return false;
        scroll.smoothScrollBy(0, direction * Math.round(scroll.getHeight() * 0.7f));
        return true;
    }

    CricketScorecard(LinearLayout card, Handler main, String[] teams, String[] leagues) {
        this.card = card;
        this.main = main;
        this.teams = Arrays.asList(teams);
        this.leagues = Arrays.asList(leagues);
        Context ctx = card.getContext();
        density = ctx.getResources().getDisplayMetrics().density;
        seen = ctx.getSharedPreferences("scorecard_seen_live", Context.MODE_PRIVATE);
        try {
            regular = ctx.getResources().getFont(R.font.outfit_regular);
            medium = ctx.getResources().getFont(R.font.outfit_medium);
        } catch (RuntimeException ignored) {
            // The system font is fine.
        }
    }

    /** Starts reading while the card is open; the first draw says so until the scores arrive. */
    void open() {
        if (thread != null) return;
        row = 0;
        toTop = true;
        frame();
        if (matches == null) {
            body.removeAllViews();
            body.addView(cell("Loading scorecard…", 0, 14, regular, DIM, Gravity.START));
        } else {
            draw();
        }
        thread = new HandlerThread("scorecard");
        thread.start();
        Handler h = new Handler(thread.getLooper());
        bg = h;
        h.post(new Runnable() {
            @Override
            public void run() {
                if (bg != h) return;
                List<Match> list = fetchMatches();
                String want = chosenMatch;
                Match pick = null;
                if (list != null) {
                    for (Match m : list) if (m.id.equals(want)) pick = m;
                    if (pick == null && !list.isEmpty()) pick = list.get(0);
                }
                List<Innings> inn = pick == null ? null : fetchInnings(pick);
                String pickId = pick == null ? null : pick.id;
                main.post(() -> {
                    if (bg != h) return;
                    failed = list == null;
                    if (list != null) matches = list;
                    if (pickId != null && inn != null) innings.put(pickId, inn);
                    if (chosenMatch == null || !hasMatch(chosenMatch)) chosenMatch = pickId;
                    draw();
                });
                if (bg == h) h.postDelayed(this, REFRESH_MS);
            }
        });
    }

    void close() {
        if (thread == null) return;
        bg.removeCallbacksAndMessages(null);
        thread.quit();
        thread = null;
        bg = null;
    }

    /**
     * Keys while the card has focus: Left / Right along the focused tab row; Down to the innings tabs, then on down
     * the scores; Up back up the scores, to the match tabs, then (false) to the button, which closes the card.
     */
    boolean onKey(int keyCode) {
        if (matches == null || matches.isEmpty()) {
            return keyCode == KeyEvent.KEYCODE_DPAD_DOWN || keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                    || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT;
        }
        List<Innings> inn = innings.get(chosenMatch);
        boolean hasInnings = inn != null && !inn.isEmpty();
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                int step = keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1;
                if (row == 0) moveMatch(step);
                else if (hasInnings) moveInnings(inn, step);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (row == 0 && hasInnings) {
                    row = 1;
                    draw();
                    return true;
                }
                scrollBy(1);
                return true;                                   // the card fills the screen: Down never leaves it
            case KeyEvent.KEYCODE_DPAD_UP:
                if (scrollBy(-1)) return true;
                if (row == 1) {
                    row = 0;
                    draw();
                    return true;
                }
                return false;
            default:
                return false;
        }
    }

    private void moveMatch(int step) {
        int at = indexOf(chosenMatch);
        int next = Math.max(0, Math.min(matches.size() - 1, at + step));
        if (next == at) return;
        Match m = matches.get(next);
        chosenMatch = m.id;
        toTop = true;
        draw();
        Handler h = bg;
        if (h == null) return;
        // Read the newly chosen match's innings at once rather than at the next refresh.
        h.post(() -> {
            List<Innings> inn = fetchInnings(m);
            main.post(() -> {
                if (bg != h || inn == null) return;
                innings.put(m.id, inn);
                if (m.id.equals(chosenMatch)) draw();
            });
        });
    }

    private void moveInnings(List<Innings> inn, int step) {
        int at = inn.size() - 1;
        Integer chosen = chosenInnings.get(chosenMatch);
        for (int i = 0; chosen != null && i < inn.size(); i++) if (inn.get(i).period == chosen) at = i;
        int next = Math.max(0, Math.min(inn.size() - 1, at + step));
        chosenInnings.put(chosenMatch, inn.get(next).period);
        toTop = true;
        draw();
    }

    private boolean hasMatch(String id) {
        return indexOf(id) >= 0;
    }

    private int indexOf(String id) {
        for (int i = 0; matches != null && i < matches.size(); i++) if (matches.get(i).id.equals(id)) return i;
        return -1;
    }

    // ---- reading ---------------------------------------------------------------------------------

    private static JSONObject get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(10_000);
            c.setReadTimeout(20_000);
            if (c.getResponseCode() != 200) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[16384];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            }
            return new JSONObject(out.toString("UTF-8"));
        } finally {
            c.disconnect();
        }
    }

    /** A followed league or team, and every India side (India A, India Women, India Under-19 too). */
    private boolean followed(JSONObject league, JSONObject event) {
        if (leagues.contains(league.optString("name"))) return true;
        JSONArray comps = event.optJSONArray("competitors");
        for (int i = 0; comps != null && i < comps.length(); i++) {
            String name = comps.optJSONObject(i).optString("displayName");
            if (teams.contains(name) || isIndia(name)) return true;
        }
        return false;
    }

    private static boolean mensInternational(JSONObject event) {
        JSONObject cls = event.optJSONObject("class");
        return cls != null && MENS_INTERNATIONAL.contains(cls.optString("internationalClassId", ""));
    }

    /**
     * Whether a match is listed: live now, or finished and either seen live today or started today (a one-day game
     * that ended while the TV was off). It goes at midnight, India time.
     */
    static boolean listed(String state, String startIso, String lastSeenLive, LocalDate today) {
        if ("in".equals(state)) return true;
        if (!"post".equals(state)) return false;
        if (today.toString().equals(lastSeenLive)) return true;
        try {
            long ms = java.time.OffsetDateTime.parse(startIso).toInstant().toEpochMilli();
            return Announcements.istDate(ms).equals(today);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** null when the feed could not be read. Live matches first, followed ones first, then the finished. */
    private List<Match> fetchMatches() {
        try {
            JSONObject feed = get(FEED);
            if (feed == null) return null;
            LocalDate today = Announcements.today();
            List<Match> out = new ArrayList<>();
            List<Integer> ranks = new ArrayList<>();
            SharedPreferences.Editor note = seen.edit();
            JSONArray sports = feed.optJSONArray("sports");
            for (int s = 0; sports != null && s < sports.length(); s++) {
                JSONArray lgs = sports.getJSONObject(s).optJSONArray("leagues");
                for (int l = 0; lgs != null && l < lgs.length(); l++) {
                    JSONObject league = lgs.getJSONObject(l);
                    JSONArray events = league.optJSONArray("events");
                    for (int e = 0; events != null && e < events.length(); e++) {
                        JSONObject ev = events.getJSONObject(e);
                        boolean mine = followed(league, ev);
                        if (!mine && !mensInternational(ev)) continue;
                        String id = ev.optString("id");
                        String state = ev.optString("status");
                        if ("in".equals(state)) note.putString(id, today.toString());
                        if (!listed(state, ev.optString("date"), seen.getString(id, ""), today)) continue;
                        out.add(match(league, ev));
                        ranks.add(("in".equals(state) ? 2 : 0) + (mine ? 1 : 0));
                    }
                }
            }
            note.apply();
            // Highest rank first; the feed's order within a rank.
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < out.size(); i++) order.add(i);
            order.sort((a, b) -> ranks.get(b) - ranks.get(a));
            List<Match> sorted = new ArrayList<>();
            for (int i : order) sorted.add(out.get(i));
            return sorted;
        } catch (Exception e) {
            return null;
        }
    }

    private static Match match(JSONObject league, JSONObject ev) {
        Match m = new Match();
        m.id = ev.optString("id");
        m.leagueId = league.optString("id");
        m.state = ev.optString("status");
        String abbr = league.optString("abbreviation");
        m.title = (abbr.isEmpty() ? league.optString("name") : abbr)
                + (ev.optString("title").isEmpty() ? "" : " · " + ev.optString("title"));
        m.note = ev.optString("summary");
        JSONObject full = ev.optJSONObject("fullStatus");
        if (full != null) m.note = full.optString("longSummary", full.optString("summary", m.note));
        StringBuilder tab = new StringBuilder();
        JSONArray comps = ev.optJSONArray("competitors");
        for (int i = 0; comps != null && i < comps.length(); i++) {
            JSONObject t = comps.optJSONObject(i);
            String score = t.optString("score");
            m.totals.add(new String[]{t.optString("displayName"), score.isEmpty() ? "Yet to bat" : score});
            m.india |= isIndia(t.optString("displayName"));
            String shortName = t.optString("abbreviation", "");
            if (shortName.isEmpty()) shortName = t.optString("displayName");
            if (i > 0) tab.append(" vs ");
            tab.append(shortName);
        }
        m.tab = tab.length() == 0 ? ev.optString("name") : tab.toString();
        return m;
    }

    /** Each innings played so far, in order; null when the summary could not be read. */
    private List<Innings> fetchInnings(Match m) {
        try {
            return readInnings(get(String.format(SUMMARY, m.leagueId, m.id)));
        } catch (Exception e) {
            return null;
        }
    }

    private static String stat(JSONObject stats, String name) {
        return stats.optString(name, "");
    }

    private static List<Innings> readInnings(JSONObject summary) {
        if (summary == null) return null;
        List<Innings> out = new ArrayList<>();
        JSONArray rosters = summary.optJSONArray("rosters");
        if (rosters == null) return out;
        Map<Integer, Innings> byPeriod = new HashMap<>();
        Map<Integer, List<Object[]>> batters = new HashMap<>();   // period -> {position, row}
        for (int t = 0; t < rosters.length(); t++) {
            JSONObject team = rosters.optJSONObject(t);
            JSONObject teamInfo = team.optJSONObject("team");
            String teamName = teamInfo == null ? "" : teamInfo.optString("displayName");
            String teamShort = teamInfo == null ? "" : teamInfo.optString("abbreviation", teamName);
            JSONArray roster = team.optJSONArray("roster");
            for (int p = 0; roster != null && p < roster.length(); p++) {
                JSONObject player = roster.optJSONObject(p);
                JSONObject athlete = player.optJSONObject("athlete");
                String name = athlete == null ? "" : athlete.optString("displayName");
                JSONArray lines = player.optJSONArray("linescores");
                for (int i = 0; lines != null && i < lines.length(); i++) {
                    JSONObject inn = lines.optJSONObject(i);
                    JSONObject stats = flatten(inn.optJSONObject("statistics"));
                    if (stats.length() == 0) {
                        JSONArray inner = inn.optJSONArray("linescores");
                        if (inner != null && inner.length() > 0) {
                            stats = flatten(inner.optJSONObject(0).optJSONObject("statistics"));
                        }
                    }
                    int period = inn.optInt("period", stats.optInt("inningsNumber", 1));
                    boolean batted = "1".equals(stat(stats, "batted"));
                    String overs = stat(stats, "overs");
                    boolean bowled = !overs.isEmpty() && !"0".equals(overs) && !"-".equals(overs);
                    if (!batted && !bowled) continue;
                    Innings in = byPeriod.get(period);
                    if (in == null) {
                        in = new Innings();
                        in.period = period;
                        byPeriod.put(period, in);
                    }
                    if (batted) {
                        in.team = teamName;
                        in.teamShort = teamShort;
                        // The dismissal and "at the crease" sit in statistics.batting (older feeds: on the innings).
                        JSONObject bat = inn.optJSONObject("batting");
                        JSONObject statistics = inn.optJSONObject("statistics");
                        if (bat == null && statistics != null) bat = statistics.optJSONObject("batting");
                        String how;
                        if ("1".equals(stat(stats, "outs"))) {
                            JSONObject outDetails = bat == null ? null : bat.optJSONObject("outDetails");
                            // ESPN writes "c &amp; b" and the keeper's "&dagger;" as HTML entities.
                            how = outDetails == null ? "out" : android.text.Html.fromHtml(
                                    outDetails.optString("shortText", "out"),
                                    android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim();
                        } else {
                            how = "not out";
                        }
                        boolean atCrease = bat != null && bat.optBoolean("active");
                        String[] r = {name + (atCrease ? " *" : ""), how, stat(stats, "runs"),
                                stat(stats, "ballsFaced"), stat(stats, "fours"), stat(stats, "sixes"),
                                stat(stats, "strikeRate")};
                        List<Object[]> list = batters.get(period);
                        if (list == null) batters.put(period, list = new ArrayList<>());
                        list.add(new Object[]{stats.optInt("battingPosition", 99), r});
                    }
                    if (bowled) {
                        in.bowling.add(new String[]{name, overs, stat(stats, "maidens"), stat(stats, "conceded"),
                                stat(stats, "wickets"), stat(stats, "economyRate")});
                    }
                }
            }
        }
        List<Integer> periods = new ArrayList<>(byPeriod.keySet());
        java.util.Collections.sort(periods);
        for (int period : periods) {
            Innings in = byPeriod.get(period);
            List<Object[]> list = batters.get(period);
            if (list != null) {
                list.sort((a, b) -> (int) a[0] - (int) b[0]);
                for (Object[] r : list) in.batting.add((String[]) r[1]);
            }
            if (in.team == null && in.batting.isEmpty()) continue;   // bowling figures alone: not an innings yet
            out.add(in);
        }
        return out;
    }

    /** {"categories":[{"stats":[{"name","displayValue"}]}]} -> {name: displayValue}. */
    private static JSONObject flatten(JSONObject statistics) {
        JSONObject out = new JSONObject();
        if (statistics == null) return out;
        JSONArray cats = statistics.optJSONArray("categories");
        for (int c = 0; cats != null && c < cats.length(); c++) {
            JSONArray stats = cats.optJSONObject(c).optJSONArray("stats");
            for (int i = 0; stats != null && i < stats.length(); i++) {
                JSONObject st = stats.optJSONObject(i);
                try {
                    out.put(st.optString("name"), st.optString("displayValue"));
                } catch (Exception ignored) {
                    // A malformed stat is left out.
                }
            }
        }
        return out;
    }

    /** "1st", "2nd", "3rd", "4th". */
    private static String ordinal(int n) {
        int mod100 = n % 100;
        String suffix = mod100 >= 11 && mod100 <= 13 ? "th"
                : n % 10 == 1 ? "st" : n % 10 == 2 ? "nd" : n % 10 == 3 ? "rd" : "th";
        return n + suffix;
    }

    // ---- drawing ---------------------------------------------------------------------------------

    private void draw() {
        frame();
        int keep = toTop ? 0 : scroll.getScrollY();
        toTop = false;
        tabsBox.removeAllViews();
        body.removeAllViews();
        if (matches == null) {
            body.addView(cell(failed ? "Could not reach the scores. Trying again…" : "Loading scorecard…", 0, 14,
                    regular, DIM, Gravity.START));
            return;
        }
        if (matches.isEmpty()) {
            body.addView(cell("No live match right now", 0, 14, regular, DIM, Gravity.START));
            return;
        }
        int at = Math.max(0, indexOf(chosenMatch));
        Match m = matches.get(at);

        // The match tabs; India's in blue.
        LinearLayout tabs = row();
        for (int i = 0; i < matches.size(); i++) {
            Match t = matches.get(i);
            String label = ("in".equals(t.state) ? "● " : "") + t.tab;
            tabs.addView(tab(label, i == at, row == 0, "in".equals(t.state), t.india));
        }
        tabsBox.addView(tabs);

        // The innings tabs, the latest chosen until another is.
        List<Innings> inn = innings.get(m.id);
        Innings shown = null;
        if (inn != null && !inn.isEmpty()) {
            Integer chosen = chosenInnings.get(m.id);
            shown = inn.get(inn.size() - 1);
            for (Innings i : inn) if (chosen != null && i.period == chosen) shown = i;
            LinearLayout itabs = row();
            for (Innings i : inn) {
                String who = i.teamShort == null || i.teamShort.isEmpty() ? "" : " · " + i.teamShort;
                itabs.addView(tab(ordinal(i.period) + " Inn" + who, i == shown, row == 1, false, false));
            }
            tabsBox.addView(spacer(4));
            tabsBox.addView(itabs);
        }
        tabsBox.addView(spacer(10));

        LinearLayout head = row();
        String badge = "in".equals(m.state) ? "● LIVE" : "RESULT";
        head.addView(cell(badge, 0, 13, medium, "in".equals(m.state) ? LIVE : ACCENT, Gravity.START));
        head.addView(cell("   " + m.title, 0, 13, regular, DIM, Gravity.START));
        body.addView(head);
        for (String[] t : m.totals) {
            LinearLayout r = row();
            r.addView(cell(t[0], 220, 17, medium, isIndia(t[0]) ? INDIA : TEXT, Gravity.START));
            r.addView(cell(t[1], 0, 17, regular, TEXT, Gravity.START));
            body.addView(r);
        }
        if (!TextUtils.isEmpty(m.note)) body.addView(cell(m.note, 0, 13, regular, DIM, Gravity.START));

        if (inn == null) {
            body.addView(spacer(8));
            body.addView(cell("Loading this match…", 0, 13, regular, DIM, Gravity.START));
            return;
        }
        if (shown != null) {
            // Batting on the left, the bowling against it on the right.
            LinearLayout sides = new LinearLayout(card.getContext());
            sides.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout left = new LinearLayout(card.getContext());
            left.setOrientation(LinearLayout.VERTICAL);
            LinearLayout right = new LinearLayout(card.getContext());
            right.setOrientation(LinearLayout.VERTICAL);
            if (!shown.batting.isEmpty()) {
                left.addView(table(new String[]{(shown.team == null ? "" : shown.team.toUpperCase()) + " BATTING",
                        "", "R", "B", "4s", "6s", "SR"}, BAT, true));
                for (String[] r : shown.batting) left.addView(table(r, BAT, false));
            }
            if (!shown.bowling.isEmpty()) {
                right.addView(table(new String[]{"BOWLING", "O", "M", "R", "W", "ECON"}, BOWL, true));
                for (String[] r : shown.bowling) right.addView(table(r, BOWL, false));
            }
            sides.addView(left);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.setMarginStart(Math.round(24 * density));
            sides.addView(right, rlp);
            body.addView(spacer(10));
            body.addView(sides);
        }
        scroll.post(() -> scroll.scrollTo(0, keep));
    }

    /**
     * A tab like the news card's: white with dark text when chosen in the focused row, a soft pill when chosen.
     * India's matches in blue.
     */
    private TextView tab(String label, boolean chosen, boolean rowFocused, boolean live, boolean india) {
        int color = chosen && rowFocused ? (india ? INDIA_DARK : 0xFF111111)
                : india ? INDIA : chosen ? TEXT : live ? 0xCCF87171 : DIM;
        TextView t = cell(label, 0, 14, medium, color, Gravity.CENTER);
        int padH = Math.round(12 * density), padV = Math.round(5 * density);
        t.setPadding(padH, padV, padH, padV);
        if (chosen) {
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(16 * density);
            g.setColor(rowFocused ? 0xFFFFFFFF : 0x33FFFFFF);
            t.setBackground(g);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(Math.round(6 * density));
        t.setLayoutParams(lp);
        return t;
    }

    private LinearLayout table(String[] cells, int[] widths, boolean header) {
        LinearLayout r = row();
        for (int i = 0; i < cells.length && i < widths.length; i++) {
            boolean name = i == 0;
            boolean dismissal = widths == BAT && i == 1;
            int color = header ? DIM : dismissal ? DIM : TEXT;
            int size = header ? 11 : dismissal ? 12 : 13;
            Typeface face = header || name ? medium : regular;
            r.addView(cell(cells[i], widths[i], size, face, color, name || dismissal ? Gravity.START : Gravity.END));
        }
        return r;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(card.getContext());
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Math.round(1.5f * density), 0, Math.round(1.5f * density));
        return r;
    }

    private TextView spacer(int dp) {
        TextView t = new TextView(card.getContext());
        t.setHeight(Math.round(dp * density));
        return t;
    }

    private TextView cell(String text, int widthDp, int sp, Typeface face, int color, int gravity) {
        TextView t = new TextView(card.getContext());
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setIncludeFontPadding(false);
        t.setGravity(gravity);
        if (face != null) t.setTypeface(face);
        if (widthDp > 0) {
            t.setLayoutParams(new LinearLayout.LayoutParams(Math.round(widthDp * density),
                    LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        return t;
    }
}
