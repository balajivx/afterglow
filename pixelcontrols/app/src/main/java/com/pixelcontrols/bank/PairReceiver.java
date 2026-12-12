package com.pixelcontrols.bank;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;

/**
 * One-time setup: a notification with a text box. The user opens Wireless debugging > Pair device with pairing code,
 * pulls down this notification and types the 6-digit code; Pixel Controls finds the pairing port itself and pairs.
 * Wireless debugging is switched on only for the setup: it goes back to how it was as soon as pairing works, when the
 * user taps Cancel, or after 10 minutes without a code. Developer options stay on (see finish()).
 */
public class PairReceiver extends BroadcastReceiver {
    static final String ACTION = "com.pixelcontrols.bank.PAIR", CANCEL = "com.pixelcontrols.bank.PAIR_CANCEL", KEY = "code";
    static final int NOTIF = 78;
    private static final long LIMIT_MS = 10 * 60_000L;

    /** Posts the "enter pairing code" notification; the caller opens Developer options (Wireless debugging is in there). */
    public static void start(Context c) {
        android.content.SharedPreferences p = BankMode.prefs(c);
        android.content.ContentResolver r = c.getContentResolver();
        if (!p.getBoolean("pairing", false)) {    // remember how things were (not again on a second tap)
            p.edit().putBoolean("pairing", true)
                    .putInt("pair_wifi", Settings.Global.getInt(r, "adb_wifi_enabled", 0)).commit();
        }
        Settings.Global.putInt(r, "development_settings_enabled", 1);
        Settings.Global.putInt(r, "adb_wifi_enabled", 1);
        c.getSystemService(android.app.AlarmManager.class).set(android.app.AlarmManager.ELAPSED_REALTIME,
                android.os.SystemClock.elapsedRealtime() + LIMIT_MS, cancelIntent(c));
        post(c, "Set up Bank mode", "In Wireless debugging tap \"Pair device with pairing code\", then type the 6-digit code "
                + "here. Wireless debugging switches off again by itself afterwards.");
    }

    public static boolean pending(Context c) { return BankMode.prefs(c).getBoolean("pairing", false); }

    private static PendingIntent cancelIntent(Context c) {
        return PendingIntent.getBroadcast(c, 1, new Intent(c, PairReceiver.class).setAction(CANCEL),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Setup over: developer options and Wireless debugging back to how they were before it. */
    static void finish(Context c) {
        android.content.SharedPreferences p = BankMode.prefs(c);
        c.getSystemService(android.app.AlarmManager.class).cancel(cancelIntent(c));
        if (!p.getBoolean("pairing", false)) return;
        android.content.ContentResolver r = c.getContentResolver();
        // Only Wireless debugging goes back. Developer options are left on: Android reports them as off to apps even
        // when they're on (so "how it was" can't be known), and switching them off also ends USB debugging.
        Settings.Global.putInt(r, "adb_wifi_enabled", p.getInt("pair_wifi", 0));
        p.edit().putBoolean("pairing", false).remove("pair_dev").commit();
        BankMode.log(c, "setup finished: Wireless debugging back to " + p.getInt("pair_wifi", 0));
    }

    static void post(Context c, String title, String text) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("bankpair", "Bank mode setup", NotificationManager.IMPORTANCE_HIGH));
        PendingIntent pi = PendingIntent.getBroadcast(c, 0, new Intent(c, PairReceiver.class).setAction(ACTION),
                PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Action a = new Notification.Action.Builder(null, "Enter code", pi)
                .addRemoteInput(new RemoteInput.Builder(KEY).setLabel("6-digit pairing code").build()).build();
        Notification.Action cancel = new Notification.Action.Builder(null, "Cancel", cancelIntent(c)).build();
        nm.notify(NOTIF, new Notification.Builder(c, "bankpair").setSmallIcon(com.pixelcontrols.R.drawable.ic_police)
                .setContentTitle(title).setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text))
                .addAction(a).addAction(cancel).setContentIntent(com.pixelcontrols.MainActivity.openSection(c, com.pixelcontrols.MainActivity.BANK_MODE)).setOngoing(true).setTimeoutAfter(LIMIT_MS).build());
    }

    @Override
    public void onReceive(Context c, Intent i) {
        if (CANCEL.equals(i.getAction())) {        // Cancel tapped, or 10 minutes passed
            c.getSystemService(NotificationManager.class).cancel(NOTIF);
            finish(c.getApplicationContext());
            return;
        }
        Bundle in = RemoteInput.getResultsFromIntent(i);
        CharSequence code = in == null ? null : in.getCharSequence(KEY);
        if (code == null) return;
        Context app = c.getApplicationContext();
        PendingResult pr = goAsync();
        post(app, "Pairing…", "Pairing Pixel Controls with Wireless debugging");
        new Thread(() -> {
            try {
                boolean ok = LocalAdb.get(app).pairWithCode(app, code.toString());
                if (ok) {
                    BankMode.setPaired(app, true);
                    finish(app);
                    app.getSystemService(NotificationManager.class).cancel(NOTIF);
                    app.getSystemService(NotificationManager.class).notify(NOTIF + 1, new Notification.Builder(app, "bankpair")
                            .setSmallIcon(com.pixelcontrols.R.drawable.ic_police).setContentTitle("Bank mode is set up")
                            .setContentText("Wireless debugging is off again. Use the Bank mode tile before opening Aadhaar or a bank app")
                            .setContentIntent(com.pixelcontrols.MainActivity.openSection(app, com.pixelcontrols.MainActivity.BANK_MODE)).setAutoCancel(true).build());
                } else {
                    post(app, "Pairing didn't work", "Check the code and try again (the code changes each time the pairing screen opens)");
                }
            } catch (Exception e) {
                Log.w("BankAdb", "pair", e);
                post(app, "Pairing didn't work", String.valueOf(e.getMessage()));
            } finally {
                pr.finish();
            }
        }).start();
    }
}
