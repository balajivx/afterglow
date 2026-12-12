package com.pixelcontrols.ui;

import android.app.UiModeManager;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;

/**
 * The app's own light / dark choice (Pixel Controls > header, the sun/moon pill): Auto follows the phone, Light and
 * Dark stick. On Android 12+ it's set as the app's night mode (UiModeManager.setApplicationNightMode), so every
 * screen and the system's own widgets in them follow; isDark() also reads the choice directly for older phones.
 */
public final class Theme {
    public static final int AUTO = 0, LIGHT = 1, DARK = 2;
    private static final String[] NAMES = {"Auto", "Light", "Dark"};

    private Theme() {}

    public static int mode(Context c) {
        return c.getSharedPreferences("ui", Context.MODE_PRIVATE).getInt("theme", AUTO);
    }

    public static String name(int mode) { return NAMES[Math.max(0, Math.min(2, mode))]; }

    /** Saves the choice and hands it to Android (which then redraws the app's screens). */
    public static void set(Context c, int mode) {
        c.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().putInt("theme", mode).apply();
        apply(c);
    }

    public static void apply(Context c) {
        if (Build.VERSION.SDK_INT < 31) return;
        UiModeManager um = c.getSystemService(UiModeManager.class);
        if (um == null) return;
        int m = mode(c);
        try {
            um.setApplicationNightMode(m == DARK ? UiModeManager.MODE_NIGHT_YES : m == LIGHT ? UiModeManager.MODE_NIGHT_NO
                    : UiModeManager.MODE_NIGHT_AUTO);
        } catch (Exception ignored) { }
    }

    public static boolean isDark(Context c) {
        int m = mode(c);
        if (m == DARK) return true;
        if (m == LIGHT) return false;
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }
}
