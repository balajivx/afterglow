package com.pixelcontrols;

import android.app.NotificationManager;
import android.content.Context;

/** Leftovers of removed features. Fast charge removed 2026-12-01: measured no faster charging (heat limits it). */
public final class Cleanup {
    private Cleanup() {}

    public static void removedFastCharge(Context c) {
        try {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            nm.cancel(81);
            nm.cancel(82);
            nm.deleteNotificationChannel("fastcharge");
            nm.deleteNotificationChannel("fastcharge_on");
            c.deleteSharedPreferences("fastcharge");
        } catch (Exception ignored) { }
    }
}
