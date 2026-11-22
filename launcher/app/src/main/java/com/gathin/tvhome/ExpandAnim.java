package com.gathin.tvhome;

import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

/**
 * A card that grows out of where it sits (the news card, the scorecard button) to fill Home below the header,
 * and folds back into it on close. The card must be a direct child of Home's root FrameLayout.
 */
final class ExpandAnim {
    private ExpandAnim() {
    }

    private static final long OPEN_MS = 300L;
    private static final long CLOSE_MS = OPEN_MS;

    /** {@code v}'s bounds in {@code root}'s coordinates. */
    static Rect bounds(View root, View v) {
        int[] r = new int[2], at = new int[2];
        root.getLocationOnScreen(r);
        v.getLocationOnScreen(at);
        int x = at[0] - r[0], y = at[1] - r[1];
        return new Rect(x, y, x + v.getWidth(), y + v.getHeight());
    }

    /** From the top of {@code top} to the bottom of the screen, as wide as {@code widths} (Home's widget area). */
    static Rect area(View root, View widths, View top) {
        Rect w = bounds(root, widths), t = bounds(root, top);
        float d = root.getResources().getDisplayMetrics().density;
        return new Rect(w.left, t.top, w.right, root.getHeight() - Math.round(24 * d));
    }

    /** Sizes {@code card} to {@code to} and grows it there out of {@code from}. */
    static void open(View card, Rect from, Rect to) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(to.width(), to.height(), Gravity.TOP | Gravity.START);
        card.setLayoutParams(lp);
        card.animate().cancel();
        card.setPivotX(0);
        card.setPivotY(0);
        card.setX(from.left);
        card.setY(from.top);
        card.setScaleX(Math.max(0.05f, from.width() / (float) Math.max(1, to.width())));
        card.setScaleY(Math.max(0.05f, from.height() / (float) Math.max(1, to.height())));
        card.setAlpha(0.4f);
        card.setVisibility(View.VISIBLE);
        card.animate().x(to.left).y(to.top).scaleX(1f).scaleY(1f).alpha(1f).setDuration(OPEN_MS)
                .setInterpolator(new DecelerateInterpolator(1.6f)).withEndAction(null).start();
    }

    /**
     * Folds {@code card} back into {@code into}, the opening played backwards: the same path, time and fade, and the
     * mirror of its easing (slow to start, quick into place, as the opening is quick out and slow to settle). Then
     * hides it and runs {@code done}.
     */
    static void close(View card, Rect into, Runnable done) {
        card.animate().cancel();
        card.setPivotX(0);
        card.setPivotY(0);
        float sx = Math.max(0.05f, into.width() / (float) Math.max(1, card.getWidth()));
        float sy = Math.max(0.05f, into.height() / (float) Math.max(1, card.getHeight()));
        card.animate().x(into.left).y(into.top).scaleX(sx).scaleY(sy).alpha(0.4f).setDuration(CLOSE_MS)
                .setInterpolator(new AccelerateInterpolator(1.6f)).withEndAction(() -> {
                    card.setVisibility(View.GONE);
                    card.setScaleX(1f);
                    card.setScaleY(1f);
                    card.setAlpha(1f);
                    if (done != null) done.run();
                }).start();
    }

    /** Hides it at once (Home paused). */
    static void hideNow(View card) {
        card.animate().cancel();
        card.setVisibility(View.GONE);
        card.setScaleX(1f);
        card.setScaleY(1f);
        card.setAlpha(1f);
    }
}
