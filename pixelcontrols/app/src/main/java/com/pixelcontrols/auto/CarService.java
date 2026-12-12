package com.pixelcontrols.auto;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import com.pixelcontrols.R;

/**
 * Runs only while the phone is connected to a car's Bluetooth. Cable in, and the car takes Android Auto over USB
 * (accessory mode, within seconds; a plain charger never does) with Wi-Fi on: Wi-Fi off, so Android Auto moves to
 * the cable. Cable out: Wi-Fi back on, 15 s later (a quick re-plug keeps it wired). Once per plug-in: switching
 * back to wireless by hand sticks until the next plug-in.
 */
public class CarService extends Service {
    private static final int NOTE = 3;
    /** Connected to a car's Bluetooth right now (Low signal focus lets the car's navigation / music apps through). */
    public static volatile boolean running;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean doneThisPlug;
    private final Runnable restore = () -> Car.goWireless(this, false);
    /** Held (Car.HOLD_MS) and no cable: wireless as usual. */
    private final Runnable holdOver = () -> {
        if (Car.holding(this) && !Car.plugged(this)) {
            Car.log(this, "no cable in " + (Car.HOLD_MS / 1000) + " s: wireless");
            Car.goWireless(this, false);
        }
    };

    private final BroadcastReceiver power = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            Car.log(c, (Intent.ACTION_POWER_CONNECTED.equals(i.getAction()) ? "cable in · " : "cable out · ") + Car.state(c));
            if (Intent.ACTION_POWER_CONNECTED.equals(i.getAction())) {
                Car.prefs(c).edit().putLong("plugAt", System.currentTimeMillis()).apply();
                // Re-plugged before Wi-Fi came back: stay wired only if this is the Android Auto port again
                // (lookForCar decides; a charging-only port brings Wi-Fi back at once).
                main.removeCallbacks(restore);
                lookForCar(0);
            } else if (Intent.ACTION_POWER_DISCONNECTED.equals(i.getAction())) {
                doneThisPlug = false;
                main.removeCallbacksAndMessages(null);
                main.postDelayed(learn, 60_000);   // keep learning (wireless after unplug)
                main.postDelayed(restore, 15_000); // a quick re-plug into the Android Auto port stays wired
            }
        }
    };

    /** Wi-Fi switched on while this app holds it off for wired: Android Auto does that in the car (Car.wifiCameBack). */
    private final BroadcastReceiver wifi = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (isInitialStickyBroadcast()) return;   // the state at registration, not a change
            int st = i.getIntExtra(android.net.wifi.WifiManager.EXTRA_WIFI_STATE, -1);
            if (st == android.net.wifi.WifiManager.WIFI_STATE_ENABLED)   // once per switch-on (not ENABLING too)
                main.post(() -> Car.wifiCameBack(c));
        }
    };

    /** Android Auto starting / stopping (its CarConnection broadcast): learn what this car does. */
    private final BroadcastReceiver projection = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            main.postDelayed(() -> Car.learnKind(c), 3000);   // the USB / Wi-Fi state settles a moment later
        }
    };
    private final Runnable learn = new Runnable() {
        @Override
        public void run() {
            Car.learnKind(CarService.this);
            main.postDelayed(this, 60_000);   // once a minute while in the car: one tiny query, no wakeups of its own
        }
    };

    public static void start(Context c) {
        try {
            c.startForegroundService(new Intent(c, CarService.class));
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        running = true;
        Car.prefs(this).edit().putInt("aa_wifi_back", 0).apply();   // a new car session: count afresh
        Car.log(this, "car connected: " + Car.prefs(this).getString("car", "?") + " · " + Car.state(this));
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("car", "In the car", NotificationManager.IMPORTANCE_MIN));
        String car = Car.prefs(this).getString("car", "the car");
        startForeground(NOTE, new Notification.Builder(this, "car").setSmallIcon(R.drawable.ic_car)
                .setContentTitle("Android Auto · " + car)
                .setContentText(Car.auto(this) ? "Plug in the cable for wired Android Auto" : "Use the tile to switch")
                .setOngoing(true).setContentIntent(com.pixelcontrols.MainActivity.openSection(this, com.pixelcontrols.MainActivity.ANDROID_AUTO)).build());
        IntentFilter f = new IntentFilter(Intent.ACTION_POWER_CONNECTED);
        f.addAction(Intent.ACTION_POWER_DISCONNECTED);
        registerReceiver(power, f);
        registerReceiver(wifi, new IntentFilter(android.net.wifi.WifiManager.WIFI_STATE_CHANGED_ACTION));
        registerReceiver(projection, new IntentFilter("androidx.car.app.connection.action.CAR_CONNECTION_UPDATED"));
        main.postDelayed(learn, 20_000);
        if (Car.plugged(this)) lookForCar(0); // already plugged in when the car's Bluetooth came up
        else if (Car.auto(this) && Car.WIRELESS.equals(Car.kind(this)) && Car.holdWireless(this))
            main.postDelayed(holdOver, Car.HOLD_MS);
    }

    /**
     * After plug-in, check every second for up to 20 s for the car's Android Auto USB handshake. The car's
     * charging-only port never does it: then nothing changes, and if Wi-Fi was off from an earlier wired plug-in
     * (the cable moved from the Android Auto port to the charging port), it comes back on.
     */
    /**
     * After plug-in, look every second for up to 20 s (the USB data link takes a moment). The Android Auto port
     * (handshake, or learned): wired. The charging port (no data link, or learned): nothing, and Wi-Fi back if an
     * earlier plug-in turned it off. A data port not seen before: ask once which it is (remembered).
     */
    private void lookForCar(int tries) {
        if (!Car.plugged(this)) return;
        Car.Port port = Car.port(this);
        if (port != Car.Port.UNKNOWN && Car.dataLink(this)) {
            if (Car.currentEntry(this) == null && port == Car.Port.ANDROID_AUTO)
                Car.learnPort(this, Car.portKey(this), true, Ports.DETECTED);   // the car's handshake: list it
            else Ports.touch(this, Car.portKey(this));
        }
        if (port == Car.Port.ANDROID_AUTO && Car.holding(this)) {   // plugged in during the first minute
            main.removeCallbacks(holdOver);
            doneThisPlug = true;
            Car.holdToWired(this);
            return;
        }
        if (port == Car.Port.ANDROID_AUTO && !doneThisPlug && Car.auto(this) && Car.wifiOn(this)
                && Car.aaRunning(this) && !Car.accessory(this) && Car.WIRELESS.equals(Car.kind(this))) {
            // Wireless already running: this car ignores the cable until it's plugged in again. Say so at once.
            // Asking at once failed on 9 Dec: a replug while wireless is still up is ignored too. goWired watches for
            // the wireless session to end and asks then (Car.checkWiredStarted).
            Car.log(this, "wireless running at plug-in: Wi-Fi off, will ask to replug once wireless stops · " + Car.state(this));
            Car.goWired(this);
            doneThisPlug = true;
            return;
        }
        if (port == Car.Port.ANDROID_AUTO) {
            Car.log(this, "Android Auto port after " + tries + " s · " + Car.state(this)
                    + (doneThisPlug ? " · already done this plug-in" : !Car.auto(this) ? " · automatic switch is off" : ""));
            if (!doneThisPlug && Car.auto(this) && Car.wifiOn(this)) {
                if (Car.wiredByItself(this)) Car.log(this, "this car starts wired by itself: Wi-Fi left alone");
                else waitForOwnWired(0);
            }
            doneThisPlug = true;
            return;
        }
        if (port == Car.Port.UNKNOWN && Car.dataLink(this)) {
            if (!doneThisPlug) {
                Car.log(this, "new data port, asking · " + Car.state(this));
                CarPortReceiver.ask(this, Car.portKey(this));
            }
            doneThisPlug = true;
            return;
        }
        if (tries < 20) { main.postDelayed(() -> lookForCar(tries + 1), 1000); return; }
        Car.log(this, (Car.dataLink(this) ? "charging port (learned) · " : "charging port (no data link in 20 s) · ") + Car.state(this));
        Car.goWireless(this, false); // wireless Android Auto needs Wi-Fi
    }

    /**
     * A car that runs wired Android Auto by itself (e.g. the Sony XAV-AX5000, wired only) never needs Wi-Fi off.
     * The car did the USB handshake: give Android Auto 10 s to start over the cable on its own; if it does, remember
     * this car and leave Wi-Fi alone from now on. Otherwise (a car that stays wireless): Wi-Fi off.
     */
    private void waitForOwnWired(int tries) {
        if (!Car.plugged(this)) return;
        if (Car.aaWired(this)) {
            Car.learnKind(this);
            Car.wiredStarted(this);
            return;
        }
        // A car seen running wireless doesn't start wired on its own: no point waiting.
        if (!Car.WIRELESS.equals(Car.kind(this)) && Car.accessory(this) && tries < 10) { main.postDelayed(() -> waitForOwnWired(tries + 1), 1000); return; }
        if (Car.wifiOn(this)) Car.goWired(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        Car.log(this, "car disconnected");
        main.removeCallbacksAndMessages(null);
        try {
            unregisterReceiver(power);
        } catch (Exception ignored) {
        }
        try {
            unregisterReceiver(wifi);
            unregisterReceiver(projection);
        } catch (Exception ignored) {
        }
        Car.goWireless(this, false); // leaving the car: Wi-Fi as it was
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }
}
