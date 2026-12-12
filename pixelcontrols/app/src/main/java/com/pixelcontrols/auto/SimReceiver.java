package com.pixelcontrols.auto;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

/**
 * Testing without the car, from a computer only (requires android.permission.DUMP, which only the adb shell has):
 *   adb shell am broadcast -n com.pixelcontrols/.auto.SimReceiver --es car "My Car" --ez connected true
 *   adb shell am broadcast -n com.pixelcontrols/.auto.SimReceiver --ez accessory true    (the car's USB handshake)
 * Plugging in is simulated with `dumpsys battery set ac 1` / `dumpsys battery reset`.
 * Also on-device test hooks for the no-daemon features (tests/device_check.sh):
 *   --ez lowsignal true|false     Low signal ON / OFF exactly as the tile does it
 *   --ez lite true|false          Lite adblock's Private DNS switch + watchdog, without changing the adblock setting
 */
public class SimReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        if (i.getBooleanExtra("btlist", false)) {   // --ez btlist true: paired devices, their class, car or not
            try {
                for (android.bluetooth.BluetoothDevice d : android.bluetooth.BluetoothAdapter.getDefaultAdapter().getBondedDevices()) {
                    int cls = d.getBluetoothClass() == null ? -1 : d.getBluetoothClass().getDeviceClass();
                    android.util.Log.i("PCCar", "paired: " + d.getName() + " class=0x" + Integer.toHexString(cls) + " car=" + Car.isCar(d));
                }
            } catch (Exception e) {
                android.util.Log.i("PCCar", "paired: " + e);
            }
            return;
        }
        if (i.getBooleanExtra("batterycheck", false) || i.hasExtra("batterynotify")) {
            final Context app = c.getApplicationContext();
            final String pkg = i.getStringExtra("batterynotify");
            final PendingResult done = goAsync();
            new Thread(() -> {
                try {
                    if (pkg != null) com.pixelcontrols.battery.BatteryWatch.sample(app, pkg);
                    else com.pixelcontrols.battery.BatteryWatch.check(app, true);
                } finally { done.finish(); }
            }).start();
            return;
        }
        if (i.hasExtra("autolevel")) {   // --ef autolevel -1..1: Auto brightness level, as the app's bar sets it
            com.pixelcontrols.brightness.AutoBrightnessGuard.setLevel(c.getApplicationContext(), i.getFloatExtra("autolevel", 0f));
            return;
        }
        if (i.getBooleanExtra("batteryprobe", false)) {   // --ez batteryprobe true: log the Battery watch signals
            final Context app = c.getApplicationContext();
            final PendingResult done = goAsync();
            new Thread(() -> { try { com.pixelcontrols.battery.BatteryProbe.run(app); } finally { done.finish(); } }).start();
            return;
        }
        if (i.hasExtra("bankpair")) {   // --es bankpair 123456: pair Bank mode with the code on the pairing screen
            final String code = i.getStringExtra("bankpair");
            final Context app = c.getApplicationContext();
            final PendingResult pr = goAsync();
            new Thread(() -> {
                try {
                    boolean ok = com.pixelcontrols.bank.LocalAdb.get(app).pairWithCode(app, code);
                    if (ok) com.pixelcontrols.bank.BankMode.setPaired(app, true);
                    android.util.Log.i("BankAdb", "pair result " + ok);
                } catch (Exception e) { android.util.Log.i("BankAdb", "pair failed: " + e); }
                pr.finish();
            }).start();
            return;
        }
        if (i.hasExtra("bankapps")) {   // --ez bankapps true|false: put the chosen apps away / back (settings untouched)
            final boolean away = i.getBooleanExtra("bankapps", true);
            final Context app = c.getApplicationContext();
            final PendingResult pr = goAsync();
            new Thread(() -> {
                long t = System.currentTimeMillis();
                try {
                    if (away) com.pixelcontrols.bank.BankMode.on(app, s -> android.util.Log.i("BankMode", "step " + s), false);
                    else com.pixelcontrols.bank.BankMode.off(app, s -> android.util.Log.i("BankMode", "step " + s), false);
                    android.util.Log.i("BankMode", "bankapps " + away + " OK in " + (System.currentTimeMillis() - t) + " ms");
                } catch (Exception e) { android.util.Log.i("BankMode", "bankapps " + away + " FAILED: " + e.getMessage()); }
                pr.finish();
            }).start();
            return;
        }
        if (i.hasExtra("spaketest")) {   // loads the pairing library and runs one SPAKE2 step (no pairing)
            try {
                Class<?> ctxC = Class.forName("io.github.muntashirakon.crypto.spake2.Spake2Context");
                Class<?> roleC = Class.forName("io.github.muntashirakon.crypto.spake2.Spake2Role");
                Object alice = roleC.getField("Alice").get(null), bob = roleC.getField("Bob").get(null);
                java.lang.reflect.Constructor<?> mk = ctxC.getConstructor(roleC, byte[].class, byte[].class);
                Object a = mk.newInstance(alice, "phone".getBytes(), "app".getBytes());
                Object b = mk.newInstance(bob, "app".getBytes(), "phone".getBytes());
                java.lang.reflect.Method gen = ctxC.getMethod("generateMessage", byte[].class), proc = ctxC.getMethod("processMessage", byte[].class);
                byte[] ma = (byte[]) gen.invoke(a, (Object) "123456".getBytes()), mb = (byte[]) gen.invoke(b, (Object) "123456".getBytes());
                byte[] ka = (byte[]) proc.invoke(a, (Object) mb), kb = (byte[]) proc.invoke(b, (Object) ma);
                android.util.Log.i("BankAdb", "spake2 OK: both sides got the same " + ka.length + "-byte key: " + java.util.Arrays.equals(ka, kb));
            } catch (Throwable e) { android.util.Log.i("BankAdb", "spake2 FAILED: " + e + " / " + e.getCause()); }
            return;
        }
        if (i.hasExtra("bankconnect")) {   // connects and runs "id" (shows the connection works), then disconnects
            final Context app = c.getApplicationContext();
            final PendingResult pr = goAsync();
            new Thread(() -> {
                try {
                    com.pixelcontrols.bank.LocalAdb a = com.pixelcontrols.bank.LocalAdb.get(app);
                    boolean ok = a.connectLocal(app);
                    android.util.Log.i("BankAdb", "connect " + ok + " id=" + a.shell("id").trim());
                    a.disconnect();
                } catch (Exception e) { android.util.Log.i("BankAdb", "connect failed: " + e); }
                pr.finish();
            }).start();
            return;
        }
        if (i.hasExtra("devprobe")) {   // read-only: logs what the app is told. Never write back what it reads:
            // Android 17 hides these from apps (reads 0 while on), so a write-back would switch them off.
            android.content.ContentResolver r = c.getContentResolver();
            for (String k : new String[]{"development_settings_enabled", "adb_enabled", "adb_wifi_enabled"}) {
                try { android.util.Log.i("PCDev", "devprobe " + k + " reads " + Settings.Global.getString(r, k)); }
                catch (RuntimeException e) { android.util.Log.i("PCDev", "devprobe " + k + " read refused: " + e); }
            }
            android.util.Log.i("PCDev", "devprobe adbd running=" + com.pixelcontrols.devoptions.DevOptions.adbdRunning()
                    + " tile isOn=" + com.pixelcontrols.devoptions.DevOptions.isOn(c));
            return;
        }
        if (i.hasExtra("lowsignal") || i.hasExtra("lite")) {
            final Context app = c.getApplicationContext();
            final boolean ls = i.hasExtra("lowsignal"), on = i.getBooleanExtra(ls ? "lowsignal" : "lite", false);
            final PendingResult done = goAsync();
            new Thread(() -> {
                try {
                    if (ls) {
                        if (on) com.pixelcontrols.LowSignal.turnOn(app); else com.pixelcontrols.LowSignal.turnOff(app);
                    } else {
                        if (on) com.pixelcontrols.adblock.Adblock.liteOn(app); else com.pixelcontrols.adblock.Adblock.liteOff(app);
                    }
                } finally {
                    done.finish();
                }
            }).start();
            return;
        }
        if (i.hasExtra("fcprobe")) {   // --es fcprobe "secure:key=value,...": can the app read it / write that value back?
            android.content.ContentResolver r = c.getContentResolver();
            for (String spec : i.getStringExtra("fcprobe").split(",")) {
                String[] tk = spec.split(":", 2), kv = tk[1].split("=", 2);
                String read;
                try { read = tk[0].equals("secure") ? Settings.Secure.getString(r, kv[0]) : tk[0].equals("global") ? Settings.Global.getString(r, kv[0]) : Settings.System.getString(r, kv[0]); }
                catch (SecurityException e) { read = "UNREADABLE"; }
                String write = "skipped";
                if (kv.length > 1) {
                    try {
                        if (tk[0].equals("secure")) Settings.Secure.putString(r, kv[0], kv[1]);
                        else if (tk[0].equals("global")) Settings.Global.putString(r, kv[0], kv[1]);
                        else Settings.System.putString(r, kv[0], kv[1]);
                        write = "ok";
                    } catch (Exception e) { write = "refused: " + e.getClass().getSimpleName(); }
                }
                android.util.Log.i("SettingsProbe", "probe " + spec + " read=" + read + " write=" + write);
            }
            return;
        }
        if (i.hasExtra("accessory")) Car.prefs(c).edit().putBoolean("sim_accessory", i.getBooleanExtra("accessory", false)).apply();
        // --ez data true|false, --es port "data:1500mA:5000mV": a port as the car's would look (tests); --ez simreset true
        if (i.hasExtra("aa")) Car.prefs(c).edit().putBoolean("sim_aa", i.getBooleanExtra("aa", false)).apply();
        if (i.hasExtra("data")) Car.prefs(c).edit().putBoolean("sim_data", i.getBooleanExtra("data", false)).apply();
        if (i.hasExtra("port")) Car.prefs(c).edit().putString("sim_port", i.getStringExtra("port")).apply();
        if (i.getBooleanExtra("simreset", false)) Car.prefs(c).edit().remove("sim_data").remove("sim_port").remove("sim_accessory").remove("sim_aa").apply();
        if (i.getBooleanExtra("forgetports", false)) Car.forgetPorts(c);
        if (i.hasExtra("forgetcar")) {   // --es forgetcar TestCar: drop a simulated car's ports and what was learned of it
            String car = i.getStringExtra("forgetcar");
            Ports.forgetCar(c, car);
            Car.prefs(c).edit().remove("kind_" + car).remove("selfwired_" + car).apply();
            if (car.equals(Car.prefs(c).getString("car", null)) && !CarService.running) Car.prefs(c).edit().remove("car").apply();
        }
        if (i.hasExtra("answer")) {   // --es answer yes|no: as if the user tapped the port question
            Intent a = new Intent(c, CarPortReceiver.class).setAction("yes".equals(i.getStringExtra("answer")) ? CarPortReceiver.YES : CarPortReceiver.NO)
                    .putExtra("key", Car.portKey(c));
            new CarPortReceiver().onReceive(c, a);
        }
        if (i.hasExtra("connected")) {
            if (i.getBooleanExtra("connected", false)) {
                Car.prefs(c).edit().putString("car", i.getStringExtra("car")).apply();
                CarService.start(c);
            } else {
                c.stopService(new Intent(c, CarService.class));
                Car.goWireless(c, false);
            }
        }
    }
}
