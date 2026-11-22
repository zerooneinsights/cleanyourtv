package com.gathin.tvhome;

import android.os.Handler;
import android.os.HandlerThread;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.View;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * config.xml show_cricket: a live score card on Home, under the ticker, while a followed match is in progress
 * (cricket_teams by team name, cricket_leagues by league name). Reads ESPN's public cricket scoreboard only while
 * Home is resumed: every 30 s while a followed match is live, every 5 minutes otherwise, and a minute after a
 * failure. With no followed match live the card is gone.
 */
final class CricketCard {
    private static final String FEED =
            "https://site.web.api.espn.com/apis/v2/scoreboard/header?sport=cricket&lang=en&region=in";
    private static final long LIVE_MS = 30_000L;
    private static final long IDLE_MS = 300_000L;
    private static final long RETRY_MS = 60_000L;
    private static final int LIVE = 0xFFF87171;
    private static final int DIM = 0xB3FFFFFF;

    private final TextView view;
    private final Handler main;
    private final List<String> teams;
    private final List<String> leagues;
    private HandlerThread thread;
    private volatile Handler bg;
    /** What the live listener is told: nothing followed live, a followed match live, India playing. */
    static final int NONE_LIVE = 0, FOLLOWED_LIVE = 1, INDIA_LIVE = 2;

    /** Told on the main thread after each read what's live (the scorecard button's colour). */
    private java.util.function.IntConsumer liveListener;

    void setLiveListener(java.util.function.IntConsumer listener) {
        liveListener = listener;
    }

    /** A line per followed match live (India, India A, IPL…), as last read; empty with none. */
    private List<CharSequence> scores = new ArrayList<>();
    /** Announcements, events and subscriptions due, most important first; they take turns with the score. */
    private List<CharSequence> items = new ArrayList<>();
    /** Shown only when there's nothing else (the society's latest update). */
    private CharSequence fallback;
    /** Which line is showing; like the weather line, the next flips up every TURN_MS. */
    private int turn;
    private static final long TURN_MS = 5_000L;
    private final Runnable next = () -> {
        turn++;
        show(true);
    };

    void setFallback(CharSequence text) {
        fallback = text;
        show(false);
    }

    /** The lines that take turns ahead of the live score (announcements, events, subscriptions due). Main thread. */
    void setItems(List<CharSequence> lines) {
        items = new ArrayList<>(lines);
        show(false);
    }

    /** Announcements and dues first, then the live score; the society's latest only when there's neither. */
    private List<CharSequence> lines() {
        List<CharSequence> all = new ArrayList<>(items);
        all.addAll(scores);
        if (all.isEmpty() && fallback != null) all.add(fallback);
        return all;
    }

    private void show(boolean flip) {
        main.removeCallbacks(next);
        List<CharSequence> all = lines();
        view.setVisibility(all.isEmpty() ? View.GONE : View.VISIBLE);
        if (all.isEmpty()) return;
        int at = Math.floorMod(turn, all.size());
        CharSequence line = all.get(at);
        // Several lines take turns, each using the whole width for its details (no count); a single one stays put.
        if (all.size() > 1 && thread != null) main.postDelayed(next, TURN_MS);
        if (flip) flipTo(line);
        else view.setText(line);
    }

    /** The old line folds away upwards and the new one flips up into place from below (as the weather line). */
    private void flipTo(CharSequence line) {
        float d = view.getResources().getDisplayMetrics().density;
        view.setCameraDistance(8000 * d);
        view.setPivotY(view.getHeight() / 2f);
        view.animate().cancel();
        view.animate().rotationX(-90f).translationY(-6 * d).alpha(0f).setDuration(170).withEndAction(() -> {
            view.setText(line);
            view.setRotationX(90f);
            view.setTranslationY(6 * d);
            view.animate().rotationX(0f).translationY(0f).alpha(1f).setDuration(240).withEndAction(null).start();
        }).start();
    }

    CricketCard(TextView view, Handler main, String[] teams, String[] leagues) {
        this.view = view;
        // One line, cut at its end rather than ellipsized: an ellipsis breaks the LIVE / ANNOUNCEMENT / DUE badges.
        view.setSingleLine(false);
        view.setMaxLines(1);
        view.setEllipsize(null);
        this.main = main;
        this.teams = Arrays.asList(teams);
        this.leagues = Arrays.asList(leagues);
    }

    void start() {
        if (thread != null) return;
        thread = new HandlerThread("cricket");
        thread.start();
        show(false);                                                      // the lines take turns again
        Handler h = new Handler(thread.getLooper());
        bg = h;
        h.post(new Runnable() {
            @Override
            public void run() {
                if (bg != h) return;
                List<JSONObject[]> live = fetch();
                if (live != null) {
                    List<CharSequence> text = new ArrayList<>();
                    for (JSONObject[] match : live) {
                        text.add(format(view.getContext(), java.util.Collections.singletonList(match)));
                    }
                    int what = live.isEmpty() ? NONE_LIVE : india(live) ? INDIA_LIVE : FOLLOWED_LIVE;
                    main.post(() -> {
                        if (bg != h) return;
                        scores = text;
                        show(false);
                        if (liveListener != null) liveListener.accept(what);
                    });
                }
                if (bg == h) h.postDelayed(this, live == null ? RETRY_MS : live.isEmpty() ? IDLE_MS : LIVE_MS);
            }
        });
    }

    void stop() {
        if (thread == null) return;
        main.removeCallbacks(next);
        bg.removeCallbacksAndMessages(null);
        thread.quit();
        thread = null;
        bg = null;
    }

    /** Followed matches in progress as {league, event} pairs; null when the feed could not be read. */
    private List<JSONObject[]> fetch() {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(FEED).openConnection();
            c.setConnectTimeout(10_000);
            c.setReadTimeout(15_000);
            if (c.getResponseCode() != 200) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[16384];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            }
            List<JSONObject[]> live = new ArrayList<>();
            JSONArray sports = new JSONObject(out.toString("UTF-8")).optJSONArray("sports");
            for (int s = 0; sports != null && s < sports.length(); s++) {
                JSONArray lgs = sports.getJSONObject(s).optJSONArray("leagues");
                for (int l = 0; lgs != null && l < lgs.length(); l++) {
                    JSONObject league = lgs.getJSONObject(l);
                    boolean leagueFollowed = leagues.contains(league.optString("name"));
                    JSONArray events = league.optJSONArray("events");
                    for (int e = 0; events != null && e < events.length(); e++) {
                        JSONObject event = events.getJSONObject(e);
                        if (!"in".equals(event.optString("status"))) continue;
                        if (leagueFollowed || hasTeam(event)) live.add(new JSONObject[]{league, event});
                    }
                }
            }
            return live;
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Whether India (any India side: "India", "India A", "India Women") is in one of the live matches. */
    private static boolean india(List<JSONObject[]> live) {
        for (JSONObject[] m : live) {
            JSONArray comps = m[1].optJSONArray("competitors");
            for (int i = 0; comps != null && i < comps.length(); i++) {
                if (CricketScorecard.isIndia(comps.optJSONObject(i).optString("displayName"))) return true;
            }
        }
        return false;
    }

    private boolean hasTeam(JSONObject event) {
        JSONArray comps = event.optJSONArray("competitors");
        for (int i = 0; comps != null && i < comps.length(); i++) {
            String name = comps.optJSONObject(i).optString("displayName");
            if (teams.contains(name) || CricketScorecard.isIndia(name)) return true;   // India A, Women, U-19 too
        }
        return false;
    }

    /**
     * The first followed match on one line, like the weather: "● LIVE  NZ 368 · IND 159/1 (39 ov) · 1st Test · Stumps",
     * with "+N more" when several are live. The full scorecard is the top bar's scorecard drop-down.
     */
    private static CharSequence format(android.content.Context ctx, List<JSONObject[]> live) {
        JSONObject event = live.get(0)[1];
        SpannableStringBuilder s = new SpannableStringBuilder();
        int start = s.length();
        s.append("● LIVE");
        s.setSpan(new HomeSpans.Pill(ctx, 0xFFDC2626, 0, 0xFFFFFFFF, 0.62f), start, s.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.append("   ");
        JSONArray comps = event.optJSONArray("competitors");
        for (int i = 0; comps != null && i < comps.length(); i++) {
            JSONObject team = comps.optJSONObject(i);
            String score = team.optString("score");
            String name = team.optString("abbreviation", "");
            if (name.isEmpty()) name = team.optString("displayName");
            if (i > 0) s.append(" · ");
            s.append(name).append(' ');
            start = s.length();
            s.append(score.isEmpty() ? "yet to bat" : score);
            if (score.isEmpty()) {
                s.setSpan(new ForegroundColorSpan(DIM), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        start = s.length();
        // The state ("Stumps", "Drinks", "Lunch") before the match's name, so a long line loses the name, not it.
        String state = event.optString("summary");
        if (!state.isEmpty() && !"Live".equals(state)) s.append(" · ").append(state);
        String title = event.optString("title");
        if (!title.isEmpty()) s.append(" · ").append(title);
        s.setSpan(new ForegroundColorSpan(DIM), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (live.size() > 1) {
            start = s.length();
            s.append("   +").append(String.valueOf(live.size() - 1)).append(" more");
            s.setSpan(new ForegroundColorSpan(DIM), start, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return s;
    }
}
