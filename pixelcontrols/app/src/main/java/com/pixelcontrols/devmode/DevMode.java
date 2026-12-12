package com.pixelcontrols.devmode;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.util.Log;

/**
 * "Aadhaar mode": developer options, USB / Wi-Fi debugging and accessibility services off, and back on, with one tap. Apps like Aadhaar (in.gov.uidai.pehchaan)
 * and banking/UPI apps refuse to run while they're on ("Security violation detected"): its code reads
 * development_settings_enabled, adb_enabled and adb_wifi_enabled, and the enabled accessibility services (on this phone
 * Fermata Auto's, from outside the Play Store). This really switches them off (nothing is faked);
 * ON puts back exactly what was on before. Needs WRITE_SECURE_SETTINGS (install.sh).
 */
public final class DevMode {
    private DevMode() {}

    private static final String TAG = "DevMode";
    static final String[] KEYS = {"development_settings_enabled", "adb_enabled", "adb_wifi_enabled"};

    public static SharedPreferences prefs(Context c) { return c.getSharedPreferences("devmode", Context.MODE_PRIVATE); }

    public static boolean isOn(Context c) {
        ContentResolver r = c.getContentResolver();
        String a11y = Settings.Secure.getString(r, "enabled_accessibility_services");
        return Settings.Global.getInt(r, "development_settings_enabled", 0) == 1 || Settings.Global.getInt(r, "adb_enabled", 0) == 1
                || (a11y != null && !a11y.isEmpty());
    }

    /** In Aadhaar mode right now (set by off(), cleared by on()). */
    public static boolean active(Context c) { return prefs(c).getBoolean("active", false); }

    /** Off: remembers what was on (only when entering Aadhaar mode, so a second tap can't overwrite it), then all off. */
    public static boolean off(Context c) {
        ContentResolver r = c.getContentResolver();
        SharedPreferences p = prefs(c);
        if (!p.getBoolean("active", false)) {
            SharedPreferences.Editor e = p.edit();
            for (String k : KEYS) e.putInt(k, Settings.Global.getInt(r, k, 0));
            String a11y = Settings.Secure.getString(r, "enabled_accessibility_services");
            if (a11y != null && !a11y.isEmpty()) e.putString("a11y", a11y); else e.remove("a11y");   // never an old list
            e.putBoolean("saved", true).putBoolean("active", true).commit();
        }
        try {
            Settings.Secure.putString(r, "enabled_accessibility_services", "");
            Settings.Secure.putInt(r, "accessibility_enabled", 0);
            // Debugging first (needs developer options to still be on for Android to accept it), then the options.
            Settings.Global.putInt(r, "adb_wifi_enabled", 0);
            Settings.Global.putInt(r, "adb_enabled", 0);
            Settings.Global.putInt(r, "development_settings_enabled", 0);
            Log.i(TAG, "Aadhaar mode on: developer options, debugging, accessibility off");
            return !isOn(c);
        } catch (SecurityException ex) {
            Log.w(TAG, "refused (run install.sh)", ex);
            return false;
        }
    }

    /**
     * On: accessibility services as they were, developer options on, USB debugging on (always: it's how this phone is
     * normally used), Wi-Fi debugging if it was on. Returns false if Android didn't switch USB debugging on; the tile
     * then opens Developer options so it's one tap by hand.
     */
    public static boolean on(Context c) {
        ContentResolver r = c.getContentResolver();
        SharedPreferences p = prefs(c);
        try {
            String a11y = p.getString("a11y", null);
            if (a11y != null) {
                Settings.Secure.putString(r, "enabled_accessibility_services", a11y);
                Settings.Secure.putInt(r, "accessibility_enabled", 1);
            }
            Settings.Global.putInt(r, "development_settings_enabled", 1);
            try { Thread.sleep(300); } catch (InterruptedException ignored) { }   // let Android see the options on first
            Settings.Global.putInt(r, "adb_enabled", 1);
            if (p.getInt("adb_wifi_enabled", 0) == 1) Settings.Global.putInt(r, "adb_wifi_enabled", 1);
            p.edit().putBoolean("active", false).apply();
            boolean ok = false;
            for (int i = 0; i < 10 && !ok; i++) {        // Android applies it a moment later; check for up to 1 s
                try { Thread.sleep(100); } catch (InterruptedException ignored) { }
                ok = Settings.Global.getInt(r, "adb_enabled", 0) == 1;
            }
            // On Android 17 apps read adb_enabled as 0 even when on, so "unconfirmed" isn't a failure there.
            Log.i(TAG, "Aadhaar mode off: developer options on, USB debugging " + (ok ? "on" : "set (unconfirmed: Android hides it from apps)"));
            return ok;
        } catch (SecurityException ex) {
            Log.w(TAG, "refused (run install.sh)", ex);
            return false;
        }
    }
}
