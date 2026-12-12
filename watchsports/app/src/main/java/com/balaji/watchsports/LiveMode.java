package com.balaji.watchsports;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.PowerManager;

import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Live mode (v1.9, smarter in v2.0, 2026-11-27): a switch for the matches you want live.
 *
 * RULE (the user's, 2026-11-27): only the user turns Live mode ON (the Settings switch, `set(c, true)` from
 * MainActivity, nothing else). Nothing here may switch it on by itself, not even when a favourite is playing.
 * Turning OFF is where it helps: the user's switch or "Turn off" button, or automatically (match over, 24 h idle).
 *
 * On, it works out by itself which favourite is live (India cricket, Arsenal, an F1 session) and fetches that
 * sport every [FAST_MS] (2 min) instead of the widget's 15-30 min, telling the face to redraw. A Test at stumps
 * counts as still on (it waits for the next day). Once the match it followed is over it switches itself off and
 * says so ("Live mode off · ARS 2–1 MNC").
 *
 * With no favourite live it waits without going online (one wake an hour, cache only) and reminds you once an
 * hour (silently at night, 23:00-07:00) with what's next and a "Turn off" button; it wakes for a known start.
 * After [GIVE_UP_MS] of waiting with nothing live it switches itself off.
 *
 * Live data: cricket from ESPN's scoreboard; Arsenal's score and minute from ESPN (`Feed.arsenalLive`); F1's
 * running order and Ferraris from ESPN (`Feed.applyF1Order`).
 *
 * Battery: ~30 small fetches an hour while a favourite is in play (a football match ~60, an ODI ~200); one
 * offline wake an hour while waiting. Nothing runs when the switch is off.
 */
public class LiveMode extends BroadcastReceiver {
    static final long FAST_MS = 2 * 60_000L;
    static final long HOUR = 3600_000L;
    /** Waiting this long with no favourite live: switch off (the reminder says so). */
    static final long GIVE_UP_MS = 24 * HOUR;
    private static final String PREFS = "livemode", OFF = "com.balaji.watchsports.LIVE_OFF";
    private static final int NOTE_WAIT = 4401, NOTE_DONE = 4402;

    static boolean on(Context c) {
        return prefs(c).getBoolean("on", false);
    }

    /** The switch. On: check straight away (it plans its own next check). Off: cancel everything. */
    static void set(Context c, boolean on) {
        prefs(c).edit().putBoolean("on", on).putBoolean("seen", false).putLong("onAt", System.currentTimeMillis())
                .putLong("waitAt", System.currentTimeMillis()).putLong("noted", 0).apply();
        if (on) at(c, System.currentTimeMillis() + 1000);
        else { cancel(c); unnote(c, NOTE_WAIT); forget(c); }
    }

    // ---- One chosen match (v2.2, 2026-11-28): the match screen's "Live scores" button.
    // Following a match is Live mode on for that match only (any sport the app lists, favourites or other scores);
    // tapping the button again stops it. Putting a match on the face is separate (Pin), at the usual pace or this one.
    // Still the user's rule: only that tap turns it on; it turns itself off when the match ends.

    /**
     * A match's identity across fetches. India cricket and Arsenal: the feed's event id (Arsenal's line turns into
     * the score once it's on: "Arsenal 2–1 Man City"). F1 (ref "next" becomes "last") and other scores: sport,
     * feed and teams or race name, which stay the same from start to result.
     */
    static String key(Feed.Item i) {
        boolean byId = (i.sport == Feed.CRICKET || i.sport == Feed.FOOTBALL) && i.ref != null && !i.ref.isEmpty();
        return byId ? i.sport + "#" + i.ref : i.sport + "|" + (i.sport == Feed.OTHER && i.tag != null ? i.tag : "") + "|" + i.head;
    }

    /** Live scores for this one match: Live mode on, following it. (The face is Pin's business.) */
    static void follow(Context c, Feed.Item i) {
        set(c, true);
        prefs(c).edit().putString("fKey", key(i)).putInt("fSport", i.sport).putString("fTag", i.tag)
                .putString("fComp", i.competition).putString("fHead", i.head).apply();
    }

    /** The match screen's button turned off: stop, if it's this match being followed. */
    static void unfollow(Context c, Feed.Item i) {
        if (following(c, i)) set(c, false);
    }

    static boolean following(Context c, Feed.Item i) {
        return on(c) && key(i).equals(prefs(c).getString("fKey", null));
    }

    /** The followed match among [all], or null. */
    static Feed.Item followed(Context c, List<Feed.Item> all) {
        String k = prefs(c).getString("fKey", null);
        if (k == null || !on(c)) return null;
        for (Feed.Item i : all) if (k.equals(key(i))) return i;
        return null;
    }

    private static void forget(Context c) {
        prefs(c).edit().remove("fKey").remove("fSport").remove("fTag").remove("fComp").remove("fHead").apply();
    }

    private static void faceChanged(Context c) {
        ComplicationDataSourceUpdateRequester.create(c, new ComponentName(c, NextUpComplication.class)).requestUpdateAll();
    }

    /** One check of the followed match: fetch only its feed while it's on (or about to be), then plan the next. */
    private static void tickFollow(Context c, SharedPreferences p) {
        long now = System.currentTimeMillis();
        int sport = p.getInt("fSport", Feed.CRICKET);
        String head = p.getString("fHead", "");
        List<Feed.Item> all = Feed.cached(c.getCacheDir(), true);
        Feed.Item f = followed(c, all);
        boolean near = f == null || f.live || Feed.startOf(f) - now < FAST_MS;
        boolean fetched = false;
        if (near && hasNetwork(c)) {
            if (sport == Feed.OTHER) all = Feed.loadOther(c.getCacheDir(), p.getString("fTag", ""), p.getString("fComp", null));
            else {
                Set<Integer> only = new HashSet<>();
                only.add(sport);
                Feed.load(c.getCacheDir(), false, only);
                all = Feed.cached(c.getCacheDir(), true);
            }
            fetched = Feed.lastFetched > 0;
            f = followed(c, all);
        }
        if (fetched) {
            Moments.check(c, all);
            c.getSharedPreferences("fetch", Context.MODE_PRIVATE).edit().putLong("appAt", now).apply();
            faceChanged(c);
        }
        if (f != null && f.live) {
            p.edit().putBoolean("seen", true).putLong("waitAt", now).apply();
            unnote(c, NOTE_WAIT);
            at(c, Feed.isLive(f, now) ? now + FAST_MS : Math.max(now + FAST_MS, Feed.startOf(f) - 5 * 60_000L));
            return;
        }
        if (f != null && f.past) {   // over: say how it ended
            off(c);
            note(c, NOTE_DONE, "Live scores off · match over", f.head + (f.body == null ? "" : " · " + f.body), true);
            return;
        }
        if (f == null && p.getBoolean("seen", false) && fetched) {   // was on, and the feed no longer lists it
            off(c);
            note(c, NOTE_DONE, "Live scores off", head + " · no longer in the feed (over)", true);
            return;
        }
        // Not started yet (or not found yet): wake for its start, give up after a day.
        if (now - p.getLong("waitAt", now) > GIVE_UP_MS) {
            off(c);
            note(c, NOTE_WAIT, "Live scores off", head + " · not live within a day", true);
            return;
        }
        long next = now + HOUR;
        if (f != null) next = Math.min(next, Math.max(now + FAST_MS, Feed.startOf(f) - 5 * 60_000L));
        else if (!fetched) next = now + FAST_MS * 3;   // no answer yet: try again soon
        at(c, next);
    }

    /** What the switch is about to do, from what's cached: "Following NZ v IND", or that it will wait. */
    static String describe(Context c) {
        String fh = prefs(c).getString("fHead", null);
        if (on(c) && fh != null) return "Following " + fh;
        long now = System.currentTimeMillis();
        List<Feed.Item> all = Feed.cached(c.getCacheDir());
        List<Feed.Item> live = Feed.liveMatches(Feed.favourites(all), now);
        if (!live.isEmpty()) return "Following " + live.get(0).head + " live";
        Feed.Item m = soonest(all, now);
        return m == null ? "No favourite match live. I'll remind you hourly."
                : "No favourite live yet. Next: " + m.head + ", " + Feed.when(startOf(m)) + ". I'll wait.";
    }

    /** After a restart (planned checks are lost) or when the app opens: plan the next check again. */
    static void resume(Context c) {
        if (on(c)) at(c, System.currentTimeMillis() + 1000);
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            resume(c);
            return;
        }
        if (OFF.equals(intent.getAction())) {   // "Turn off" on the reminder
            set(c, false);
            return;
        }
        if (!on(c)) return;
        PendingResult done = goAsync();
        PowerManager.WakeLock lock = c.getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WatchSports:live");
        lock.acquire(30_000L);
        new Thread(() -> {
            try {
                tick(c.getApplicationContext());
            } catch (Exception e) {
                at(c, System.currentTimeMillis() + FAST_MS);   // try again in a bit
            } finally {
                if (lock.isHeld()) lock.release();
                done.finish();
            }
        }).start();
    }

    /** One check: fetch the sports in play, then plan the next check (or turn off). */
    private static void tick(Context c) {
        long now = System.currentTimeMillis();
        SharedPreferences p = prefs(c);
        if (p.getString("fKey", null) != null) {
            tickFollow(c, p);
            return;
        }
        List<Feed.Item> all = Feed.cached(c.getCacheDir());
        Set<Integer> sports = due(all, now);
        boolean fetched = false;
        // In play, about to start, or no answer yet: ask the feeds. Waiting: keep to the cache.
        if ((all.isEmpty() || !sports.isEmpty()) && hasNetwork(c)) {
            all = Feed.load(c.getCacheDir(), false, all.isEmpty() ? null : sports);
            fetched = Feed.lastFetched > 0;
        }
        List<Feed.Item> live = Feed.liveMatches(Feed.favourites(all), now);
        if (fetched) {
            Moments.check(c, all);   // a wicket or a result since the last look: buzz
            // The widget's next answer comes from this cache without going online again (see "appAt").
            c.getSharedPreferences("fetch", Context.MODE_PRIVATE).edit().putLong("appAt", now)
                    .putBoolean("live", !live.isEmpty())
                    .putInt("liveSport", live.isEmpty() ? Feed.CRICKET : live.get(0).sport).apply();
            ComplicationDataSourceUpdateRequester.create(c, new ComponentName(c, NextUpComplication.class)).requestUpdateAll();
        }
        Feed.Item following = null;   // a favourite's match that is on (in play, or a Test at stumps)
        for (Feed.Item i : Feed.favourites(all)) if (i.live && (following == null || Feed.isLive(i, now))) following = i;
        if (following != null) {
            p.edit().putBoolean("seen", true).putInt("sport", following.sport).putLong("waitAt", now).apply();
            unnote(c, NOTE_WAIT);
        }

        long next;
        if (!live.isEmpty()) {
            next = now + FAST_MS;
        } else if (following != null) {
            next = Math.max(now + FAST_MS, startOf(following) - 5 * 60_000L);   // stumps: the next day's start
        } else if (p.getBoolean("seen", false)) {
            finished(c, all, p.getInt("sport", Feed.CRICKET));   // the match it followed is over
            return;
        } else {
            // Nothing live: wait offline, remind hourly, wake for a known start.
            Feed.Item m = soonest(all, now);
            if (now - p.getLong("waitAt", now) > GIVE_UP_MS) {
                off(c);
                note(c, NOTE_WAIT, "Live mode off", "No favourite match was live for a day", true);
                return;
            }
            if (now - p.getLong("noted", 0) >= HOUR - 60_000L) {
                String next1 = m == null ? "Nothing coming up yet" : "Next: " + m.head + ", " + Feed.when(startOf(m));
                note(c, NOTE_WAIT, "Live mode on · no favourite live", next1, !night(now));
                p.edit().putLong("noted", now).apply();
            }
            next = now + HOUR;
            if (m != null) next = Math.min(next, Math.max(now + FAST_MS, startOf(m) - 5 * 60_000L));
        }
        at(c, next);
    }

    /** The followed match is over: switch off and say how it ended. */
    private static void finished(Context c, List<Feed.Item> all, int sport) {
        off(c);
        unnote(c, NOTE_WAIT);
        Feed.Item last = null;
        for (Feed.Item i : Feed.favourites(all))
            if (i.sport == sport && i.past && (last == null || i.time > last.time)) last = i;
        note(c, NOTE_DONE, "Live mode off · match over",
                last == null ? "Back to normal updates" : last.head + (last.body == null ? "" : " · " + last.body), true);
    }

    /** 23:00-07:00: reminders go in silently. */
    static boolean night(long t) {
        int h = java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()).getHour();
        return h >= 23 || h < 7;
    }

    /** The favourite sports to fetch now: in play, or starting within [FAST_MS]. */
    static Set<Integer> due(List<Feed.Item> all, long now) {
        Set<Integer> s = new HashSet<>();
        for (Feed.Item i : Feed.favourites(all)) {
            if (i.past) continue;
            if (Feed.isLive(i, now) || (startOf(i) - now < FAST_MS && startOf(i) > now - HOUR)) s.add(i.sport);
        }
        return s;
    }

    /** The favourite that starts (or resumes) soonest, or null. */
    static Feed.Item soonest(List<Feed.Item> all, long now) {
        Feed.Item next = null;
        for (Feed.Item i : Feed.favourites(all)) {
            if (i.past || (i.live && i.resume <= 0)) continue;
            if (startOf(i) > now - HOUR && (next == null || startOf(i) < startOf(next))) next = i;
        }
        return next;
    }

    private static long startOf(Feed.Item i) {
        return i.live && i.resume > 0 ? i.resume : i.time;
    }

    private static void off(Context c) {
        prefs(c).edit().putBoolean("on", false).putBoolean("seen", false).apply();
        cancel(c);
        forget(c);
    }

    private static void note(Context c, int id, String title, String text, boolean alert) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        String ch = alert ? "livemode" : "livemode_quiet";
        NotificationChannel nc = new NotificationChannel(ch, alert ? "Live mode" : "Live mode (night)",
                alert ? NotificationManager.IMPORTANCE_DEFAULT : NotificationManager.IMPORTANCE_LOW);
        if (alert) {
            nc.enableVibration(true);
            nc.setVibrationPattern(new long[]{0, 60});   // one light tap
        }
        nm.createNotificationChannel(nc);
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(c, ch).setSmallIcon(R.drawable.icon)
                .setContentTitle(title).setContentText(text).setContentIntent(open).setAutoCancel(true)
                .setCategory(Notification.CATEGORY_STATUS);
        if (id == NOTE_WAIT && on(c)) {
            PendingIntent off = PendingIntent.getBroadcast(c, 8, new Intent(c, LiveMode.class).setAction(OFF),
                    PendingIntent.FLAG_IMMUTABLE);
            b.addAction(new Notification.Action.Builder(null, "Turn off", off).build());
        }
        nm.notify(id, b.build());
    }

    private static void unnote(Context c, int id) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(id);
    }

    private static void at(Context c, long when) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent pi = pending(c);
        // Exact even when the watch dozes (Android lets it fire about every 9 minutes then; every 2 when awake).
        if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
    }

    private static void cancel(Context c) {
        c.getSystemService(AlarmManager.class).cancel(pending(c));
    }

    private static PendingIntent pending(Context c) {
        return PendingIntent.getBroadcast(c, 7, new Intent(c, LiveMode.class).setAction("tick"),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static boolean hasNetwork(Context c) {
        try {
            android.net.ConnectivityManager cm = c.getSystemService(android.net.ConnectivityManager.class);
            return cm == null || cm.getActiveNetwork() != null;
        } catch (Exception e) {
            return true;
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
