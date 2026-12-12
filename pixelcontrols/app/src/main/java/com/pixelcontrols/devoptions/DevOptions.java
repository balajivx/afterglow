package com.pixelcontrols.devoptions;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.util.Log;

/**
 * Developer options, one tap away (2.11): the Quick Settings tile and the launcher shortcut open Android's Developer
 * options page directly.
 *
 * 2.16: no on/off check any more. Android 17 hides development_settings_enabled from apps (reads come back 0 even
 * while the options are on, like adb_enabled), so the old check sent the user to About phone with a wrong "off"
 * message. Now it always opens Developer options; if they really are off, Android's own page says so, and About
 * phone (Build number x7) is only the fallback when Settings can't open the page at all.
 *
 * 2.28: works even when Developer options are off. Tapping Build number 7 times only sets
 * Global development_settings_enabled=1, so we write that ourselves (WRITE_SECURE_SETTINGS) before opening the page.
 * We can't read the real value on Android 17, so it's always written; Android ignores a write of the same value, and
 * this key never touches adb_enabled (writing that one drops the USB adb link).
 *
 * 2.29: on/off toggle (Quick Settings tile). Off works like Settings' own switch: Wireless + USB debugging off, then
 * Developer options off. On: Developer options on, then USB debugging. State: Android 17 hides both keys from apps, so
 * the tile asks whether adbd is running (init.svc.adbd, readable by apps): debugging on = options on. Just after our own
 * write it trusts what we set, since adbd takes a moment to start/stop.
 */
public final class DevOptions {
    private DevOptions() {}

    private static final String TAG = "DevOptions";
    private static final long SETTLE_MS = 5000;

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("devoptions", Context.MODE_PRIVATE); }

    /** "running"/"stopped" from init.svc.adbd, or null if the app can't read it. */
    public static Boolean adbdRunning() {
        try {
            String v = (String) Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class, String.class).invoke(null, "init.svc.adbd", "");
            return v == null || v.isEmpty() ? null : "running".equals(v);
        } catch (Throwable t) { return null; }
    }

    /** Best guess at whether Developer options are on (see class comment). */
    public static boolean isOn(Context c) {
        SharedPreferences p = prefs(c);
        boolean mine = p.getBoolean("on", true);
        if (System.currentTimeMillis() - p.getLong("set_at", 0) < SETTLE_MS) return mine;
        Boolean adbd = adbdRunning();
        return adbd != null ? adbd : mine;
    }

    private static void remember(Context c, boolean on) {
        prefs(c).edit().putBoolean("on", on).putLong("set_at", System.currentTimeMillis()).apply();
    }

    /** Developer options on, then USB debugging (Android only accepts it once the options are on). Blocks ~0.3 s. */
    public static boolean turnOn(Context c) {
        try {
            Settings.Global.putInt(c.getContentResolver(), "development_settings_enabled", 1);
            try { Thread.sleep(300); } catch (InterruptedException ignored) { }
            Settings.Global.putInt(c.getContentResolver(), "adb_enabled", 1);
            remember(c, true);
            Log.i(TAG, "toggle: developer options + USB debugging on");
            return true;
        } catch (Exception e) { Log.w(TAG, "toggle on refused", e); return false; }
    }

    /** Like Settings' switch: Wireless + USB debugging off first, then Developer options. */
    public static boolean turnOff(Context c) {
        try {
            Settings.Global.putInt(c.getContentResolver(), "adb_wifi_enabled", 0);
            Settings.Global.putInt(c.getContentResolver(), "adb_enabled", 0);
            Settings.Global.putInt(c.getContentResolver(), "development_settings_enabled", 0);
            remember(c, false);
            Log.i(TAG, "toggle: debugging + developer options off");
            return true;
        } catch (Exception e) { Log.w(TAG, "toggle off refused", e); return false; }
    }

    static Intent devIntent() {
        return new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
    }

    static Intent aboutIntent() {
        return new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
    }

    /** Switches Developer options on (the Build-number-x7 effect). False if Android refused the write. */
    static boolean enable(Context c) {
        try {
            boolean ok = Settings.Global.putInt(c.getContentResolver(), "development_settings_enabled", 1);
            if (ok && !prefs(c).getBoolean("on", true)) remember(c, true);
            return ok;
        }
        catch (Exception e) { return false; }
    }

    /** Turns Developer options on and opens them; About phone (tap Build number x7) only if that fails. */
    public static void open(Context c) {
        if (!enable(c)) {
            try { c.startActivity(aboutIntent()); } catch (Exception ignored) { }
            return;
        }
        try { c.startActivity(devIntent()); }
        catch (ActivityNotFoundException | SecurityException e) {
            try { c.startActivity(aboutIntent()); } catch (Exception ignored) { }
        }
    }
}
