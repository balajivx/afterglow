package com.balaji.watchsports;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.provider.Settings;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/**
 * Battery watchdog (v2.1, 2026-11-27, the user's pick: the Wi-Fi checks + fast idle drain). Tells you when
 * something is eating the battery, once per problem until it clears:
 *
 *   1. Wireless debugging still on after 30 min (it keeps Wi-Fi up all day: three drain episodes in November).
 *      "Turn off" button (needs WRITE_SECURE_SETTINGS, granted over adb at install; else it says how).
 *   2. Wi-Fi held on for 30 min while the phone's Bluetooth link is up and the watch isn't charging (26 Nov: a
 *      Settings screen left open in the background held Wi-Fi from 08:13 all day, ~15% of the battery).
 *   3. Draining fast while idle: over [IDLE_LIMIT] %/h across at least 90 min off the charger with the screen
 *      mostly off (normal is ~1 %/h). Screen time from usage events (GET_USAGE_STATS, granted over adb at
 *      install); without it, the total rate against a higher limit.
 *
 * Quiet 23:00-07:00 unless the drain is severe ([SEVERE] %/h). Cost: a non-waking inexact alarm every 15 min,
 * so it only runs when the watch is awake anyway; nothing goes online.
 */
public class BatteryGuard extends BroadcastReceiver {
    static final long MIN = 60_000L, HOLD_MS = 30 * MIN, WINDOW_MS = 90 * MIN, KEEP_MS = 4 * 3600_000L;
    static final double IDLE_LIMIT = 3.0, TOTAL_LIMIT = 4.5, SEVERE = 6.0;
    private static final String PREFS = "batteryguard", ADB_OFF = "com.balaji.watchsports.ADB_OFF";
    private static final int NOTE_ADB = 4501, NOTE_WIFI = 4502, NOTE_DRAIN = 4503;

    static boolean on(Context c) {
        return prefs(c).getBoolean("on", true);
    }

    static void set(Context c, boolean on) {
        prefs(c).edit().putBoolean("on", on).apply();
        if (on) schedule(c);
        else {
            c.getSystemService(AlarmManager.class).cancel(pending(c));
            for (int id : new int[]{NOTE_ADB, NOTE_WIFI, NOTE_DRAIN}) unnote(c, id);
        }
    }

    /** Every 15 min, inexact and non-waking: it runs when the watch is awake for something else. */
    static void schedule(Context c) {
        if (!on(c)) return;
        c.getSystemService(AlarmManager.class).setInexactRepeating(AlarmManager.RTC,
                System.currentTimeMillis() + 15 * MIN, AlarmManager.INTERVAL_FIFTEEN_MINUTES, pending(c));
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        String a = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(a)) { schedule(c); return; }
        if (ADB_OFF.equals(a)) {
            try {
                Settings.Global.putInt(c.getContentResolver(), "adb_wifi_enabled", 0);
                unnote(c, NOTE_ADB);
            } catch (SecurityException e) {
                note(c, NOTE_ADB, "Turn off Wireless debugging", "Settings › Developer options › Wireless debugging, then swipe back out of Settings", false, false);
            }
            return;
        }
        if (!on(c)) return;
        try {
            check(c, System.currentTimeMillis());
        } catch (Exception ignored) {
        }
    }

    static void check(Context c, long now) {
        SharedPreferences p = prefs(c);
        Intent bat = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int level = bat == null ? -1 : bat.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100
                / Math.max(1, bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
        boolean charging = bat != null && bat.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        boolean night = LiveMode.night(now);

        // 1. Wireless debugging left on.
        boolean adb = Settings.Global.getInt(c.getContentResolver(), "adb_wifi_enabled", 0) == 1;
        if (held(p, "adb", adb, now)) {
            if (!night) note(c, NOTE_ADB, "Wireless debugging is still on",
                    "It keeps Wi-Fi awake and drains the battery", true, true);
        } else if (!adb) unnote(c, NOTE_ADB);

        // 2. Wi-Fi held up with the phone's Bluetooth link there (and not charging, when Wi-Fi is on by design).
        boolean[] links = links(c);
        boolean stuck = links[0] && links[1] && !charging && !adb;
        if (held(p, "wifi", stuck, now)) {
            if (!night) note(c, NOTE_WIFI, "Wi-Fi kept on with your phone nearby",
                    "On since " + clock(p.getLong("wifi", now)) + ". A Settings screen may be open in the background: swipe out of Settings, or restart the watch",
                    true, false);
        } else if (!stuck) unnote(c, NOTE_WIFI);

        // 3. Fast drain while idle.
        List<long[]> s = samples(p);
        if (charging || level < 0) s.clear();
        else {
            s.add(new long[]{now, level});
            while (!s.isEmpty() && now - s.get(0)[0] > KEEP_MS) s.remove(0);
        }
        p.edit().putString("samples", save(s)).apply();
        if (s.size() < 2) { unnote(c, NOTE_DRAIN); return; }
        long[] first = s.get(0);
        long span = now - first[0];
        long screen = screenOnMs(c, first[0], now);   // -1: unknown (no usage access)
        double rate = rate(first[1], level, span, screen);
        double limit = screen < 0 ? TOTAL_LIMIT : IDLE_LIMIT;
        boolean fast = span >= WINDOW_MS && (screen < 0 || screen < span / 10) && rate > limit;
        if (fast) {
            if (!night || rate > SEVERE) {
                long left = (long) (level / rate * 3600_000L);
                note(c, NOTE_DRAIN, String.format(java.util.Locale.UK, "Draining %.1f%%/h while idle", rate),
                        "At this rate empty by " + clock(now + left) + (links[0] ? ". Wi-Fi is on" : "")
                                + ". Normal is about 1%/h", true, false);
            }
        } else if (rate < limit * 0.7) unnote(c, NOTE_DRAIN);
    }

    /** %/h over [span] from [from] to [to] percent (0 when the span is too short to say). Pure, tested. */
    static double rate(long from, long to, long span, long screenMs) {
        if (span < 10 * MIN) return 0;
        return Math.max(0, from - to) * 3600_000.0 / span;
    }

    /** True once [cond] has held for HOLD_MS (the start is kept in prefs under [key]; cleared when it stops). */
    static boolean held(SharedPreferences p, String key, boolean cond, long now) {
        if (!cond) { p.edit().remove(key).apply(); return false; }
        long since = p.getLong(key, 0);
        if (since == 0) { p.edit().putLong(key, now).apply(); return false; }
        return now - since >= HOLD_MS;
    }

    /** {Wi-Fi connected, phone's Bluetooth proxy connected}. */
    static boolean[] links(Context c) {
        boolean wifi = false, bt = false;
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        if (cm != null) for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            if (nc == null) continue;
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) wifi = true;
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) bt = true;
        }
        return new boolean[]{wifi, bt};
    }

    /** Screen-on time between [from] and [to] from usage events, or -1 without usage access. */
    static long screenOnMs(Context c, long from, long to) {
        try {
            UsageStatsManager um = c.getSystemService(UsageStatsManager.class);
            UsageEvents ev = um.queryEvents(from, to);
            if (ev == null) return -1;
            long total = 0, onAt = -1;
            boolean any = false;
            UsageEvents.Event e = new UsageEvents.Event();
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e);
                if (e.getEventType() == UsageEvents.Event.SCREEN_INTERACTIVE) { onAt = e.getTimeStamp(); any = true; }
                else if (e.getEventType() == UsageEvents.Event.SCREEN_NON_INTERACTIVE) {
                    any = true;
                    total += e.getTimeStamp() - (onAt < 0 ? from : onAt);
                    onAt = -1;
                }
            }
            if (onAt >= 0) total += to - onAt;
            return any ? total : -1;   // no events at all: most likely no access
        } catch (Exception e) {
            return -1;
        }
    }

    private static List<long[]> samples(SharedPreferences p) {
        List<long[]> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(p.getString("samples", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(new long[]{a.getJSONArray(i).getLong(0), a.getJSONArray(i).getLong(1)});
        } catch (Exception ignored) {
        }
        return out;
    }

    private static String save(List<long[]> s) {
        JSONArray a = new JSONArray();
        for (long[] x : s) a.put(new JSONArray().put(x[0]).put(x[1]));
        return a.toString();
    }

    private static String clock(long t) {
        return new java.text.SimpleDateFormat("HH:mm", java.util.Locale.UK).format(new java.util.Date(t));
    }

    /** One notification per problem: posted once, then left alone until it clears ([unnote]). */
    private static void note(Context c, int id, String title, String text, boolean alert, boolean adbAction) {
        SharedPreferences p = prefs(c);
        if (p.getBoolean("shown" + id, false)) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        NotificationChannel nc = new NotificationChannel("battery", "Battery watchdog", NotificationManager.IMPORTANCE_DEFAULT);
        nc.enableVibration(true);
        nc.setVibrationPattern(new long[]{0, 60, 120, 60});
        nm.createNotificationChannel(nc);
        Notification.Builder b = new Notification.Builder(c, "battery").setSmallIcon(R.drawable.icon)
                .setContentTitle(title).setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_STATUS).setAutoCancel(true).setOnlyAlertOnce(!alert);
        if (adbAction) {
            PendingIntent off = PendingIntent.getBroadcast(c, 9, new Intent(c, BatteryGuard.class).setAction(ADB_OFF),
                    PendingIntent.FLAG_IMMUTABLE);
            b.addAction(new Notification.Action.Builder(null, "Turn off", off).build());
        }
        nm.notify(id, b.build());
        p.edit().putBoolean("shown" + id, true).apply();
    }

    private static void unnote(Context c, int id) {
        prefs(c).edit().remove("shown" + id).apply();
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null) nm.cancel(id);
    }

    private static PendingIntent pending(Context c) {
        return PendingIntent.getBroadcast(c, 10, new Intent(c, BatteryGuard.class).setAction("check"),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
