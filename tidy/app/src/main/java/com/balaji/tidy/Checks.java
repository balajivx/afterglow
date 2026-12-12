package com.balaji.tidy;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;

/**
 * Health checks against the phone's actual settings (not general advice): what needs fixing comes first, what's
 * already fine is listed as OK, and a setting Android doesn't let apps read stays as plain advice. Each check
 * opens the exact Settings page; Tidy never changes settings itself.
 */
final class Checks {
    enum State { FIX, OK, ADVICE }

    static final class Check {
        final String title, detail, action;
        final State state;
        final Intent[] open;
        Check(String title, String detail, State state, String action, Intent... open) {
            this.title = title; this.detail = detail; this.state = state; this.action = action; this.open = open;
        }
    }

    static final Intent DEV = new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS);

    /** A Settings.Global / Secure / System value as text, or null when apps may not read it. */
    private static String global(ContentResolver r, String k) {
        try { return Settings.Global.getString(r, k); } catch (Exception e) { return null; }
    }

    private static String secure(ContentResolver r, String k) {
        try { return Settings.Secure.getString(r, k); } catch (Exception e) { return null; }
    }

    private static float number(String v, float dflt) {
        try { return v == null ? dflt : Float.parseFloat(v); } catch (NumberFormatException e) { return dflt; }
    }

    static List<Check> run(Context c, Scan scan) {
        ContentResolver r = c.getContentResolver();
        List<Check> out = new ArrayList<>();

        long upDays = SystemClock.elapsedRealtime() / Scan.DAY;
        out.add(new Check(upDays == 0 ? "Restarted today" : "Restarted " + upDays + (upDays == 1 ? " day ago" : " days ago"),
                "A restart every week or so clears memory apps hold on to and fixes many slowdowns. Hold the power button → Restart.",
                upDays >= 7 ? State.FIX : State.OK, null));

        String always = global(r, "mobile_data_always_on");
        out.add(new Check("Mobile data always active",
                "Keeps the mobile radio running while you're on Wi-Fi, so it drains battery all day. Developer options → "
                        + "Mobile data always active → off.",
                always == null ? State.ADVICE : "1".equals(always) ? State.FIX : State.OK, "Open Developer options", DEV));

        float anim = Math.max(number(global(r, Settings.Global.WINDOW_ANIMATION_SCALE), 1f),
                Math.max(number(global(r, Settings.Global.TRANSITION_ANIMATION_SCALE), 1f), number(global(r, Settings.Global.ANIMATOR_DURATION_SCALE), 1f)));
        out.add(new Check("Animations " + (anim == (int) anim ? String.valueOf((int) anim) : String.valueOf(anim)) + "×",
                "At 0.5× every screen opens and switches twice as fast, at no battery cost. Developer options → Window, "
                        + "Transition and Animator scale → 0.5x.",
                anim > 0.5f ? State.FIX : State.OK, "Open Developer options", DEV));

        String adbWifi = global(r, "adb_wifi_enabled");
        out.add(new Check("Wireless debugging",
                "Keeps Wi-Fi busy and drains battery while on. Turn it off when you're not using it (Developer options).",
                adbWifi == null ? State.ADVICE : "1".equals(adbWifi) ? State.FIX : State.OK, "Open Developer options", DEV));

        String wifiScan = global(r, "wifi_scan_always_enabled"), btScan = global(r, "ble_scan_always_enabled");
        boolean scanOn = "1".equals(wifiScan) || "1".equals(btScan);
        out.add(new Check("Wi-Fi and Bluetooth scanning",
                "Lets apps scan for Wi-Fi and Bluetooth even when they're off. Off saves battery; indoor location is a little less exact.",
                wifiScan == null && btScan == null ? State.ADVICE : scanOn ? State.FIX : State.OK, "Open",
                new Intent("android.settings.LOCATION_SCANNING_SETTINGS"), new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)));

        String aod = secure(r, "doze_always_on");
        out.add(new Check("Always-on display",
                "Shows the time on a dark screen all day: about 1-2% battery a day. Your choice: Display → Lock screen → Always show time and info.",
                aod == null ? State.ADVICE : "1".equals(aod) ? State.FIX : State.OK, "Open",
                new Intent("android.settings.LOCK_SCREEN_SETTINGS"), new Intent(Settings.ACTION_DISPLAY_SETTINGS)));

        if (scan != null && scan.totalBytes > 0) {
            long pct = scan.freeBytes * 100 / scan.totalBytes;
            out.add(new Check("Storage " + (100 - pct) + "% full", "Keep at least 15% free: a full phone gets slow.",
                    pct < 15 ? State.FIX : State.OK, "Open storage", new Intent(android.os.storage.StorageManager.ACTION_MANAGE_STORAGE)));
        }

        out.add(new Check("Pause unused apps", "Android can pause apps you haven't used for a few months (removes "
                + "their permissions, stops notifications). Check it's on for the apps you rarely use.", State.ADVICE, "Open",
                new Intent("android.intent.action.MANAGE_UNUSED_APPS")));
        out.add(new Check("System update", "Updates fix bugs that cause lag, battery drain and network drops.", State.ADVICE, "Check",
                new Intent("android.settings.SYSTEM_UPDATE_SETTINGS"), new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)));
        out.add(new Check("Battery saver", "Turns on by itself at a battery level you choose.", State.ADVICE, "Open",
                new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)));
        return out;
    }

    static int toFix(List<Check> l) {
        int n = 0;
        for (Check c : l) if (c.state == State.FIX) n++;
        return n;
    }
}
