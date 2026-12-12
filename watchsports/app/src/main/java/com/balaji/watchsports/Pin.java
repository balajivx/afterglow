package com.balaji.watchsports;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;

import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * One match pinned to the watch face (v2.2, 2026-11-28): the match screen's "Show on watch face" switch. The face's
 * sports slot shows it instead of its usual pick, at the widget's usual pace (it goes online for it at most every
 * NextUpComplication.MIN_GAP, ~15 min, while it's on or about to start). Independent of Live mode: with "Live
 * scores" on too, Live mode's 2-minute fetches keep it fresher and the widget doesn't go online itself.
 *
 * It unpins itself: 2 h after the match is over (the result stays that long), when the feed drops it after it was
 * seen, or after 7 days never seen. The user can unpin any time on the match screen.
 */
final class Pin {
    private static final String PREFS = "pin";
    static final long KEEP_RESULT_MS = 2 * 3600_000L, GIVE_UP_MS = 7 * 24 * 3600_000L;

    private Pin() {
    }

    static boolean any(Context c) {
        return prefs(c).getString("key", null) != null;
    }

    static boolean is(Context c, Feed.Item i) {
        return LiveMode.key(i).equals(prefs(c).getString("key", null));
    }

    /** Pins [i] (replacing any other) and redraws the face. */
    static void set(Context c, Feed.Item i) {
        prefs(c).edit().clear().putString("key", LiveMode.key(i)).putInt("sport", i.sport).putString("tag", i.tag)
                .putString("comp", i.competition).putString("head", i.head).putLong("at", System.currentTimeMillis())
                .apply();
        redraw(c);
    }

    static void clear(Context c) {
        if (!any(c)) return;
        prefs(c).edit().clear().apply();
        redraw(c);
    }

    static String head(Context c) {
        return prefs(c).getString("head", null);
    }

    /** The pinned match among [all], or null. */
    static Feed.Item find(Context c, List<Feed.Item> all) {
        String k = prefs(c).getString("key", null);
        if (k == null) return null;
        for (Feed.Item i : all) if (k.equals(LiveMode.key(i))) return i;
        return null;
    }

    /**
     * What the face shows for the pin right now (from [all], other scores included), or null; unpins when it's
     * done (see the class comment).
     */
    static Feed.Item current(Context c, List<Feed.Item> all, long now) {
        if (!any(c)) return null;
        SharedPreferences p = prefs(c);
        Feed.Item i = find(c, all);
        if (i != null) {
            if (!p.getBoolean("seen", false)) p.edit().putBoolean("seen", true).apply();
            if (i.past) {
                long pastAt = p.getLong("pastAt", 0);
                if (pastAt == 0) p.edit().putLong("pastAt", pastAt = now).apply();
                if (now - pastAt > KEEP_RESULT_MS) {
                    p.edit().clear().apply();
                    return null;
                }
            }
            return i;
        }
        // Not in the answers. Only unpin when its sport did answer (an empty cache says nothing).
        int sport = p.getInt("sport", Feed.CRICKET);
        boolean answered = false;
        for (Feed.Item x : all) if (x.sport == sport) { answered = true; break; }
        if ((answered && p.getBoolean("seen", false)) || now - p.getLong("at", now) > GIVE_UP_MS) p.edit().clear().apply();
        return null;
    }

    /** Until when a finished pinned match's result stays on the face (now + 2 h if it hasn't been seen over yet). */
    static long resultUntil(Context c, long now) {
        long pastAt = prefs(c).getLong("pastAt", 0);
        return (pastAt == 0 ? now : pastAt) + KEEP_RESULT_MS;
    }

    /** Whether the widget should go online for the pin: it's on, about to start (20 min), or not found yet. */
    static boolean due(Context c, List<Feed.Item> all, long now) {
        if (!any(c)) return false;
        Feed.Item i = find(c, all);
        if (i == null) return true;
        if (i.past) return false;
        return Feed.isLive(i, now) || (Feed.startOf(i) - now < 20 * 60_000L);
    }

    /** Fetches only the pinned match's feed; returns everything cached (other scores included). */
    static List<Feed.Item> fetch(Context c) {
        SharedPreferences p = prefs(c);
        int sport = p.getInt("sport", Feed.CRICKET);
        if (sport == Feed.OTHER) return Feed.loadOther(c.getCacheDir(), p.getString("tag", ""), p.getString("comp", null));
        Set<Integer> only = new HashSet<>();
        only.add(sport);
        Feed.load(c.getCacheDir(), false, only);
        return Feed.cached(c.getCacheDir(), true);
    }

    private static void redraw(Context c) {
        ComplicationDataSourceUpdateRequester.create(c, new ComponentName(c, NextUpComplication.class)).requestUpdateAll();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
