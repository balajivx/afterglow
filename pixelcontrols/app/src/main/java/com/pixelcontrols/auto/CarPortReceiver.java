package com.pixelcontrols.auto;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.pixelcontrols.R;

/**
 * "Is this the Android Auto port?": asked once for a car USB port with a data link that isn't known yet (the car
 * has an Android Auto port and a charging port). The answer is remembered (Car.learnPort); Yes also switches.
 */
public class CarPortReceiver extends BroadcastReceiver {
    static final String YES = "com.pixelcontrols.auto.PORT_AA", NO = "com.pixelcontrols.auto.PORT_CHARGING";
    static final int UNDO_NOTE = 6;
    static final int NOTE = 5;

    static void ask(Context c, String key) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("car_port", "Android Auto: which port", NotificationManager.IMPORTANCE_HIGH));
        PendingIntent yes = PendingIntent.getBroadcast(c, 51, new Intent(c, CarPortReceiver.class).setAction(YES).putExtra("key", key),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent no = PendingIntent.getBroadcast(c, 52, new Intent(c, CarPortReceiver.class).setAction(NO).putExtra("key", key),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        nm.notify(NOTE, new Notification.Builder(c, "car_port").setSmallIcon(R.drawable.ic_car)
                .setContentTitle("Is this the car's Android Auto port?")
                .setContentText("Asked once per port and car. Change it any time under Android Auto > Car ports.")
                .addAction(new Notification.Action.Builder(null, "Yes, go wired", yes).build())
                .addAction(new Notification.Action.Builder(null, "No, charging only", no).build())
                .setContentIntent(com.pixelcontrols.MainActivity.openSection(c, com.pixelcontrols.MainActivity.ANDROID_AUTO))
                .setAutoCancel(true).setTimeoutAfter(10 * 60_000L).build());
    }

    @Override
    public void onReceive(Context c, Intent i) {
        String key = i.getStringExtra("key");
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.cancel(NOTE);
        nm.cancel(UNDO_NOTE);
        if (key == null) return;
        boolean aa = YES.equals(i.getAction()), undo = i.getBooleanExtra("undo", false);
        Ports.Entry e = Ports.find(c, key, Ports.currentCar(c));
        if (e != null) Ports.set(c, e, aa); else Car.learnPort(c, key, aa, Ports.CHOSEN);
        if (aa && Car.plugged(c) && Car.wifiOn(c)) Car.goWired(c);
        if (!aa && Car.wifiOffByUs(c)) Car.goWireless(c, false);   // undoing "Android Auto": wireless again
        if (!undo) confirm(c, key, aa);
    }

    /** "Saved as ... · Undo" for 30 s: a wrong tap is fixed right there (and any time on the Car ports page). */
    private static void confirm(Context c, String key, boolean aa) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        PendingIntent undo = PendingIntent.getBroadcast(c, 53, new Intent(c, CarPortReceiver.class).setAction(aa ? NO : YES)
                        .putExtra("key", key).putExtra("undo", true), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent page = PendingIntent.getActivity(c, 54, new Intent(c, CarPortsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        nm.notify(UNDO_NOTE, new Notification.Builder(c, "car_port").setSmallIcon(R.drawable.ic_car)
                .setContentTitle(aa ? "Saved as the Android Auto port" : "Saved as a charging-only port")
                .setContentText("Change it any time: Pixel Controls > Android Auto > Car ports")
                .setContentIntent(page)
                .addAction(new Notification.Action.Builder(null, "Undo", undo).build())
                .setAutoCancel(true).setTimeoutAfter(30_000L).setOnlyAlertOnce(true).build());
    }
}
