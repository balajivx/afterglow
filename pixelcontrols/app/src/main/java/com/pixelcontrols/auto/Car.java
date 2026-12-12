package com.pixelcontrols.auto;

import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.hardware.usb.UsbManager;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;

/**
 * Wired / wireless Android Auto without any helper. Wireless Android Auto runs over Wi-Fi: with Wi-Fi off it ends,
 * and with the cable in, the car runs Android Auto over USB. So "wired" = Wi-Fi off (by this app) while plugged
 * into the car; "wireless" = Wi-Fi on. The app may switch Wi-Fi because it targets Android 9 (WifiManager
 * .setWifiEnabled; checked on the Pixel 9a, Android 17, 20 Nov 2026).
 */
public final class Car {
    public static final String PREFS = "car";

    private Car() {
    }

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** A car's Bluetooth (car stereo or hands-free kit), e.g. "My Car". */
    public static boolean isCar(BluetoothDevice d) {
        try {
            BluetoothClass k = d == null ? null : d.getBluetoothClass();
            if (k == null) return false;
            int dc = k.getDeviceClass();
            return dc == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO || dc == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE;
        } catch (SecurityException e) {
            return false;
        }
    }

    public static boolean auto(Context c) {
        return prefs(c).getBoolean("auto", true);
    }

    public static boolean wifiOffByUs(Context c) {
        return prefs(c).getBoolean("wifi_off", false);
    }

    /** On, or switching on. */
    public static boolean wifiOn(Context c) {
        WifiManager w = c.getApplicationContext().getSystemService(WifiManager.class);
        if (w == null) return false;
        int s = w.getWifiState();
        return s == WifiManager.WIFI_STATE_ENABLED || s == WifiManager.WIFI_STATE_ENABLING;
    }

    public static boolean plugged(Context c) {
        Intent b = c.getApplicationContext().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int p = b == null ? 0 : b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        return p == BatteryManager.BATTERY_PLUGGED_USB || p == BatteryManager.BATTERY_PLUGGED_AC;
    }

    private static Intent usbState(Context c) {
        return c.getApplicationContext().registerReceiver(null, new IntentFilter("android.hardware.usb.action.USB_STATE"));
    }

    /**
     * A USB data link with whatever the cable goes to (a computer, the car's Android Auto port). A charge-only port
     * never makes one. (On this Pixel the plug type can't tell: a computer reads as "AC" too.)
     */
    public static boolean dataLink(Context c) {
        if (prefs(c).contains("sim_data")) return prefs(c).getBoolean("sim_data", false); // SimReceiver (tests)
        Intent s = usbState(c);
        return s != null && s.getBooleanExtra("connected", false);
    }

    /** The car's USB handshake for Android Auto (accessory mode), as far as Android tells an app. */
    static boolean accessory(Context c) {
        if (prefs(c).getBoolean("sim_accessory", false)) return true; // SimReceiver (tests from a computer)
        try {
            UsbManager u = c.getSystemService(UsbManager.class);
            if (u != null && u.getAccessoryList() != null && u.getAccessoryList().length > 0) return true;
        } catch (Exception ignored) {
        }
        Intent s = usbState(c);
        return s != null && s.getBooleanExtra("accessory", false);
    }

    /** What this port looks like to the phone: data link or not, the charger's max current and voltage. */
    public static String portKey(Context c) {
        String sim = prefs(c).getString("sim_port", null);
        if (sim != null) return sim;
        Intent b = c.getApplicationContext().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int ma = b == null ? -1 : b.getIntExtra("max_charging_current", -1) / 1000;
        int mv = b == null ? -1 : b.getIntExtra("max_charging_voltage", -1) / 1000;
        return (dataLink(c) ? "data" : "power") + ":" + ma + "mA:" + mv + "mV";
    }

    public enum Port { ANDROID_AUTO, CHARGING, UNKNOWN }

    /**
     * Which of the car's ports the cable is in (2026-11-24: the car has an Android Auto port and a charging port, and
     * plugging into the charging one must never switch). No data link: charging. The car's Android Auto handshake:
     * Android Auto. Otherwise what was learned for this port (the user's answer, or wired Android Auto having
     * started on it); not learned yet: UNKNOWN (ask).
     */
    public static Port port(Context c) {
        if (!plugged(c)) return Port.UNKNOWN;
        boolean data = dataLink(c);
        Ports.Entry e = data ? Ports.find(c, portKey(c), Ports.currentCar(c)) : null;
        if (e != null && e.chosen()) return e.aa ? Port.ANDROID_AUTO : Port.CHARGING;   // the user's own answer wins
        if (accessory(c)) return Port.ANDROID_AUTO;
        if (!data) return Port.CHARGING;
        if (e != null) return e.aa ? Port.ANDROID_AUTO : Port.CHARGING;
        return Port.UNKNOWN;
    }

    /** The saved entry for the port the phone is plugged into now (null: not saved, or no data link). */
    public static Ports.Entry currentEntry(Context c) {
        return plugged(c) && dataLink(c) ? Ports.find(c, portKey(c), Ports.currentCar(c)) : null;
    }

    /** Remember this port as the Android Auto port (aa) or a charging port; how = Ports.CHOSEN / STARTED / DETECTED. */
    public static void learnPort(Context c, String key, boolean aa, String how) {
        Ports.learn(c, key, aa, how);
    }

    public static void forgetPorts(Context c) {
        Ports.forgetAll(c);
    }

    /**
     * In a car right now: its Bluetooth is connected (CarService), or the cable did the car's Android Auto USB
     * handshake. Outside a car nothing ever goes wired (6 Dec 2026: plugged into the Mac, the tile turned Wi-Fi off
     * because a saved car port looked the same as the Mac's USB port).
     */
    public static boolean inCar(Context c) {
        return CarService.running || (plugged(c) && accessory(c));
    }

    /** On the car's Android Auto port (as far as known). */
    public static boolean carOnUsb(Context c) {
        return port(c) == Port.ANDROID_AUTO;
    }

    /**
     * Android Auto is projecting (wired or wireless). Asked of Android Auto itself (its projection state provider,
     * the one androidx.car.app CarConnection reads: 0 none, 1 native, 2 projection). Car mode is NOT a sign: on this
     * Pixel (Android 17, AA 18.1) wireless AA ran on 26 Nov 2026 with the phone not in car mode.
     */
    public static boolean aaRunning(Context c) {
        if (prefs(c).contains("sim_aa")) return prefs(c).getBoolean("sim_aa", false); // SimReceiver (tests)
        try (android.database.Cursor q = c.getContentResolver().query(android.net.Uri.parse("content://androidx.car.app.connection"),
                new String[]{"CarConnectionState"}, null, null, null)) {
            if (q != null && q.moveToFirst()) return q.getInt(0) != 0;
        } catch (Exception ignored) {
        }
        try {
            android.app.UiModeManager m = c.getSystemService(android.app.UiModeManager.class);
            return m != null && m.getCurrentModeType() == android.content.res.Configuration.UI_MODE_TYPE_CAR;
        } catch (Exception e) {
            return false;
        }
    }

    // ---- what each car does, learned by watching (by Bluetooth name); nobody has to tell the app
    public static final String WIRELESS = "wireless", WIRED_ONLY = "wired";

    /** What this car was seen doing: WIRELESS (Android Auto ran over Wi-Fi with it), WIRED_ONLY (it started wired
     *  Android Auto by itself, Wi-Fi on), or null (not seen yet). */
    public static String kind(Context c, String car) { return prefs(c).getString("kind_" + car, null); }

    public static String kind(Context c) { return kind(c, prefs(c).getString("car", "?")); }

    /** This car starts wired Android Auto on its own: Wi-Fi is never touched in it. */
    public static boolean wiredByItself(Context c) { return WIRED_ONLY.equals(kind(c)); }

    /**
     * Look at what Android Auto is doing right now and learn the car from it: projecting with no USB accessory link
     * = wireless (this car has wireless Android Auto); projecting over the cable while Wi-Fi is on and this app didn't
     * switch it off = the car starts wired by itself. Wireless seen wins (a car with both: Wi-Fi switching needed).
     */
    public static void learnKind(Context c) {
        if (!CarService.running || !aaRunning(c)) return;
        String car = prefs(c).getString("car", "?"), was = kind(c, car), now;
        if (!accessory(c)) now = WIRELESS;
        else if (wifiOn(c) && !wifiOffByUs(c) && !WIRELESS.equals(was)) now = WIRED_ONLY;
        else return;
        if (now.equals(was)) return;
        prefs(c).edit().putString("kind_" + car, now).remove("selfwired_" + car).apply();
        log(c, car + ": " + (WIRELESS.equals(now) ? "has wireless Android Auto (seen running over Wi-Fi)"
                : "wired Android Auto only (started over the cable by itself): Wi-Fi never touched in this car"));
    }

    /** Every car learned so far, for the app: "My Car: wireless + wired · XAV-AX5000: wired only". */
    public static String kindsText(Context c) {
        StringBuilder b = new StringBuilder();
        for (java.util.Map.Entry<String, ?> e : prefs(c).getAll().entrySet()) {
            if (!e.getKey().startsWith("kind_")) continue;
            if (b.length() > 0) b.append(" · ");
            b.append(e.getKey().substring(5)).append(": ").append(WIRELESS.equals(e.getValue()) ? "wireless + wired" : "wired only");
        }
        return b.toString();
    }

    /** Wired Android Auto: projecting while the cable is in accessory mode (the car's Android Auto USB link). */
    public static boolean aaWired(Context c) {
        return plugged(c) && accessory(c) && aaRunning(c);
    }

    // ---- what happened in the car: the last 150 events (40 lost the start of a 9 Dec drive), shown in the app
    public static synchronized void log(Context c, String event) {
        String line = new java.text.SimpleDateFormat("dd MMM HH:mm:ss", java.util.Locale.US).format(new java.util.Date()) + "  " + event;
        android.util.Log.i("PCCar", event);
        SharedPreferences p = c.getApplicationContext().getSharedPreferences("carlog", Context.MODE_PRIVATE);
        String[] old = p.getString("log", "").split("\n");
        StringBuilder b = new StringBuilder(line);
        for (int i = 0; i < old.length && i < 149; i++) if (!old[i].isEmpty()) b.append('\n').append(old[i]);
        p.edit().putString("log", b.toString()).apply();
    }

    public static String logText(Context c) {
        return c.getApplicationContext().getSharedPreferences("carlog", Context.MODE_PRIVATE).getString("log", "");
    }

    /** Plug, port and Android Auto state in one line for the log. */
    public static String state(Context c) {
        return "plugged=" + plugged(c) + " port=" + (plugged(c) ? portKey(c) + " " + port(c) : "-") + " accessory=" + accessory(c) + " inCar=" + CarService.running
                + " wifi=" + wifiOn(c) + " aa=" + (aaRunning(c) ? (accessory(c) ? "wired" : "wireless") : "no");
    }

    /** Wired: Wi-Fi off, remembered so only this app turns it back on. False when Wi-Fi was off already. */
    @SuppressWarnings("deprecation")
    public static boolean goWired(Context c) {
        if (!wifiOn(c)) return false;
        WifiManager w = c.getApplicationContext().getSystemService(WifiManager.class);
        boolean ok = w.setWifiEnabled(false);
        if (ok) prefs(c).edit().putBoolean("wifi_off", true).putInt("aa_wifi_back", 0).putLong("wiredAt", System.currentTimeMillis())
                .putLong("fightUntil", System.currentTimeMillis() + FIGHT_MS).apply();
        log(c, ok ? "wired: Wi-Fi off" : "wired: Android refused to turn Wi-Fi off");
        if (ok) checkWiredStarted(c);
        return ok;
    }

    /** Wireless (or leaving the car): Wi-Fi back on if this app turned it off ([force]: on regardless). */
    @SuppressWarnings("deprecation")
    public static void goWireless(Context c, boolean force) {
        if (!force && !wifiOffByUs(c)) return;
        prefs(c).edit().putBoolean("wifi_off", false).putBoolean("holding", false).putInt("aa_wifi_back", 0).apply();
        log(c, "wireless: Wi-Fi on");
        c.getSystemService(android.app.NotificationManager.class).cancel(REPLUG_NOTE);
        WifiManager w = c.getApplicationContext().getSystemService(WifiManager.class);
        if (w != null && !w.isWifiEnabled()) w.setWifiEnabled(true);
    }

    /** Wired is possible only on the car's Android Auto port: the cable is in and the car did its Android Auto
     *  USB handshake. A charging-only port (the car has one of each) never does, so it never offers wired. */
    public static boolean canGoWired(Context c) {
        // A tap is the user's own choice: any cable but the charging port (no data link, or learned as charging).
        return plugged(c) && inCar(c) && port(c) != Port.CHARGING;
    }

    /** How long Wi-Fi is kept off against Android Auto switching it back on (it does, every ~5 s in the car). */
    static final long FIGHT_MS = 150_000L;
    private static int watchGen;

    /**
     * After Wi-Fi goes off for wired. The car takes the cable only if it's plugged in while NO wireless session is
     * running (9 Dec 2026: replugs while wireless was up were ignored; a replug 8 s after wireless dropped went wired
     * at once, even with Wi-Fi already back on). So: watch every second; wired running = done; the moment the
     * wireless session has ended, tell the user (sound) to unplug and plug back in. Wi-Fi is kept off meanwhile
     * (wifiCameBack) so wireless can't come back. Nothing after 2.5 min and no replug: Wi-Fi back on (wireless).
     */
    public static void checkWiredStarted(Context ctx) {
        final Context c = ctx.getApplicationContext();
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        final long wiredAt = System.currentTimeMillis();
        final boolean[] told = {false}, sawWireless = {false};
        final int me = ++watchGen;   // a newer watch (Wi-Fi off again) replaces this one
        h.post(new Runnable() {
            @Override public void run() {
                if (me != watchGen || !wifiOffByUs(c)) return;
                if (aaWired(c)) { wiredStarted(c); return; }
                long t = System.currentTimeMillis() - wiredAt;
                boolean running = aaRunning(c);
                if (running && !accessory(c)) sawWireless[0] = true;
                // Wireless was on: ask the moment it has stopped. Never on (cable went in while wireless was held
                // off): the car should go wired by itself; ask only if it hasn't after 15 s.
                if (!told[0] && plugged(c) && !running && (sawWireless[0] ? t > 1500 : t >= 15_000)) {
                    told[0] = true;
                    log(c, (sawWireless[0] ? "wireless ended " + (t / 1000) + " s after Wi-Fi off" : "no wired Android Auto 15 s after plug-in")
                            + ": asked to replug now · " + state(c));
                    replugNote(c, "Wireless Android Auto is off. Unplug the cable and plug it back in now: "
                            + "the car switches to the cable while wireless is off.");
                }
                if (t >= FIGHT_MS) {
                    if (prefs(c).getLong("plugAt", 0) > wiredAt && plugged(c)) return;   // replugged: CarService has it
                    log(c, "no wired Android Auto " + (FIGHT_MS / 1000) + " s after Wi-Fi off: Wi-Fi back on · " + state(c));
                    goWireless(c, true);
                    return;
                }
                h.postDelayed(this, 1000);
            }
        });
    }

    /** Wired Android Auto is up: clear the replug note, remember the port. */
    static void wiredStarted(Context c) {
        log(c, "wired Android Auto running · " + state(c));
        c.getSystemService(android.app.NotificationManager.class).cancel(REPLUG_NOTE);
        if (dataLink(c)) learnPort(c, portKey(c), true, Ports.STARTED);
    }

    /** Holding wireless off for the first minute in a wireless car (so a cable plugged in then goes wired at once). */
    public static boolean holding(Context c) { return prefs(c).getBoolean("holding", false); }

    /** Wireless held off after the car connects: 60 s was too short (9 Dec: plugged in at 79 s). */
    public static final long HOLD_MS = 120_000L;

    /**
     * A car with wireless Android Auto (learned) only takes the cable if wireless isn't running at the moment of
     * plug-in (MG, 26 Nov 2026). So when its Bluetooth connects with no cable in: Wi-Fi off for [ms]; a cable in that
     * time starts wired straight away; none: Wi-Fi back on and wireless starts as usual.
     */
    @SuppressWarnings("deprecation")
    public static boolean holdWireless(Context c) {
        if (!wifiOn(c)) return false;
        WifiManager w = c.getApplicationContext().getSystemService(WifiManager.class);
        if (w == null || !w.setWifiEnabled(false)) return false;
        prefs(c).edit().putBoolean("wifi_off", true).putBoolean("holding", true).putInt("aa_wifi_back", 0)
                .putLong("fightUntil", System.currentTimeMillis() + HOLD_MS).apply();
        log(c, "wireless held off for " + (HOLD_MS / 1000) + " s: plug in now for wired · " + state(c));
        return true;
    }

    /** The cable went in while holding: that's wired now (the normal checks take over). */
    public static void holdToWired(Context c) {
        prefs(c).edit().putBoolean("holding", false).putLong("wiredAt", System.currentTimeMillis())
                .putLong("fightUntil", System.currentTimeMillis() + FIGHT_MS).apply();
        log(c, "cable in while wireless was held off: wired · " + state(c));
        checkWiredStarted(c);
    }

    static void replugNote(Context c, String text) {
        android.app.NotificationManager nm = c.getSystemService(android.app.NotificationManager.class);
        nm.createNotificationChannel(new android.app.NotificationChannel("car_replug", "Android Auto: replug cable",
                android.app.NotificationManager.IMPORTANCE_HIGH));
        nm.cancel(REPLUG_NOTE);   // a fresh post, so it sounds again (the old one may still be showing)
        nm.notify(REPLUG_NOTE, new android.app.Notification.Builder(c, "car_replug").setSmallIcon(com.pixelcontrols.R.drawable.ic_car)
                .setContentTitle("Unplug and plug the cable back in")
                .setContentText(text).setStyle(new android.app.Notification.BigTextStyle().bigText(text))
                .setContentIntent(com.pixelcontrols.MainActivity.openSection(c, com.pixelcontrols.MainActivity.ANDROID_AUTO))
                .setAutoCancel(true).setTimeoutAfter(3 * 60_000L).build());
    }

    /**
     * Wi-Fi came back on while this app holds it off for wired. On 26 Nov 2026 in the car, Android Auto itself
     * switched Wi-Fi back on within 1-6 s every time (WifiController log, work source gearhead) to keep its wireless
     * session, so the car never moved to the cable. Switch it off again for as long as the hold / replug window lasts
     * (fightUntil). It used to give up after 8 times (~50 s), which let wireless back before the user replugged.
     */
    @SuppressWarnings("deprecation")
    static void wifiCameBack(Context c) {
        if (!wifiOffByUs(c) || aaWired(c) || !(plugged(c) || holding(c))) return;
        int n = prefs(c).getInt("aa_wifi_back", 0) + 1;
        prefs(c).edit().putInt("aa_wifi_back", n).apply();
        if (System.currentTimeMillis() > prefs(c).getLong("fightUntil", 0)) {
            if (prefs(c).getBoolean("wifi_off", false)) {
                log(c, "Wi-Fi switched back on " + (n - 1) + " times and no wired Android Auto: giving up · " + state(c));
                prefs(c).edit().putBoolean("wifi_off", false).apply();
                replugNote(c, "Android Auto keeps turning Wi-Fi back on in this car. For wired here, switch off "
                        + "Wireless Android Auto in Android Auto settings (or forget this car's Wi-Fi there).");
            }
            return;
        }
        WifiManager w = c.getApplicationContext().getSystemService(WifiManager.class);
        boolean ok = w != null && w.setWifiEnabled(false);
        log(c, "Wi-Fi switched back on by someone else (" + n + "): " + (ok ? "off again" : "Android refused") + " · " + state(c));
    }

    static final int REPLUG_NOTE = 4;

    /** What the tile and app say: lit = wired. */
    public static String describe(Context c) {
        boolean p = plugged(c);
        if (wifiOffByUs(c)) return p ? "Wired · tap for wireless" : "Wi-Fi off · tap to turn on";
        if (!wifiOn(c)) return "Wi-Fi is off";
        if (!p || !inCar(c)) return "Wireless";
        Port pt = port(c);
        return pt == Port.CHARGING ? "Charging port · wireless" : "Wireless · tap for wired";
    }
}
