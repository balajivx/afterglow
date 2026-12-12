package com.pixelcontrols.bank;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.IBinder;
import android.service.quicksettings.TileService;
import android.util.Log;

/**
 * Runs Bank mode on/off in the background (a few seconds; up to ~30 s for big apps) with a progress notification, so
 * it finishes even if the Quick Settings panel is closed.
 */
public class BankModeService extends Service {
    static final String CH = "bankmode";
    static final int NOTIF = 77;
    public static volatile boolean busy;
    public static volatile String status = "";

    public static void toggle(Context c) {
        if (busy) return;
        c.startForegroundService(new Intent(c, BankModeService.class));
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        if (busy) return START_NOT_STICKY;
        busy = true;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH, "Bank mode", NotificationManager.IMPORTANCE_LOW));
        // Off with apps still away (turned off with no Wi-Fi): this run brings them back.
        final boolean turningOn = !BankMode.active(this) && !BankMode.pendingRestore(this);
        startForeground(NOTIF, note(turningOn ? "Turning Bank mode on…" : "Turning Bank mode off…"));
        refreshTile();
        new Thread(() -> {
            String result;
            try {
                String r = null;
                if (turningOn) BankMode.on(this, this::step); else r = BankMode.off(this, this::step);
                result = turningOn ? "Bank mode on: open Aadhaar or your bank app now"
                        : r != null ? r : "Bank mode off: apps and settings are back";
            } catch (Exception e) {
                Log.w("BankMode", "failed", e);
                result = "Bank mode: " + e.getMessage();
            }
            status = result;
            busy = false;
            stopForeground(STOP_FOREGROUND_REMOVE);
            NotificationManager n = getSystemService(NotificationManager.class);
            n.notify(NOTIF + 1, new Notification.Builder(this, CH).setSmallIcon(com.pixelcontrols.R.drawable.ic_police)
                    .setContentTitle(result).setContentIntent(com.pixelcontrols.MainActivity.openSection(this, com.pixelcontrols.MainActivity.BANK_MODE)).setAutoCancel(true).setTimeoutAfter(60_000).build());
            refreshTile();
            stopSelf();
        }).start();
        return START_NOT_STICKY;
    }

    private void step(String what) {
        status = what;
        getSystemService(NotificationManager.class).notify(NOTIF, note(what));
    }

    private Notification note(String text) {
        return new Notification.Builder(this, CH).setSmallIcon(com.pixelcontrols.R.drawable.ic_police)
                .setContentTitle("Bank mode").setContentText(text).setOngoing(true).setProgress(0, 0, true).setContentIntent(com.pixelcontrols.MainActivity.openSection(this, com.pixelcontrols.MainActivity.BANK_MODE)).build();
    }

    private void refreshTile() {
        TileService.requestListeningState(this, new ComponentName(this, com.pixelcontrols.devmode.DevModeTileService.class));
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
