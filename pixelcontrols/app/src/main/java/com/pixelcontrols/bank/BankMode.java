package com.pixelcontrols.bank;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.provider.Settings;
import android.util.Log;

import com.pixelcontrols.devmode.DevMode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Bank mode: Aadhaar and banking apps refuse to run next to developer options, debugging, accessibility services and
 * some apps (on this phone: Fermata, which offers a screen-reading service; Aadhaar sees it even when switched off or
 * disabled, only removing it helps). Which apps: picked by the user in Pixel Controls. On: Pixel Controls opens its own Wireless debugging connection for a few seconds, keeps a
 * copy of each chosen app's install files and removes the app for this user (its data stays), then switches
 * debugging, developer options and accessibility off. Off: the same connection reinstalls each app from its copy with
 * its original installer label (so Android Auto still lists Fermata) and puts the settings back.
 */
public final class BankMode {
    private BankMode() {}

    private static final String TAG = "BankMode";
    static final String DIR = "/data/local/tmp/pixelcontrols-bankmode";

    public interface Progress { void step(String what); }

    /** A shell-user command line: Pixel Controls' own Wireless debugging connection, or Shizuku (no Wi-Fi needed). */
    interface Sh {
        String run(String cmd, int seconds) throws Exception;
        void close();
    }

    static Sh viaAdb(LocalAdb adb) {
        return new Sh() {
            public String run(String cmd, int seconds) throws Exception { return adb.shell(cmd, seconds); }
            public void close() { try { adb.disconnect(); } catch (Exception ignored) { } }
        };
    }

    /** Wireless debugging when on Wi-Fi (as before); otherwise, or if that fails, Shizuku when it's running and allowed. */
    static Sh shell(Context c, Progress p) throws Exception {
        Exception wifiErr = null;
        if (onWifi(c)) {
            try { return viaAdb(open(c, p)); } catch (Exception e) { wifiErr = e; }
        }
        if (ShizukuShell.ready()) {
            p.step("No Wi-Fi: using Shizuku…");
            log(c, "using Shizuku");
            return new ShizukuShell();
        }
        if (wifiErr != null) throw wifiErr;
        throw new Exception(ShizukuShell.running()
                ? "No Wi-Fi, and Pixel Controls isn't allowed to use Shizuku yet: open Pixel Controls > Bank mode and tap Allow"
                : "No Wi-Fi and Shizuku isn't running: join any Wi-Fi (no internet needed) and try again");
    }

    /** Apps are still put away after Bank mode was turned off with no Wi-Fi; they come back on the next Wi-Fi. */
    public static boolean pendingRestore(Context c) {
        return !active(c) && !prefs(c).getStringSet("removed", new HashSet<>()).isEmpty();
    }

    /** Asks Shizuku (when running) to allow Pixel Controls, so Bank mode can work with no Wi-Fi. */
    public static void askShizuku() { ShizukuShell.ask(); }

    public static String shizukuState() {
        return ShizukuShell.allowed() ? "ready (uses Shizuku while it's running)"
                : ShizukuShell.running() ? "tap Allow in Shizuku's prompt" : "needs Shizuku running (start it on Wi-Fi), else join any Wi-Fi";
    }

    public static Set<String> putAway(Context c) { return new HashSet<>(prefs(c).getStringSet("removed", new HashSet<>())); }

    static String label(Context c, String pkg, SharedPreferences pr) {
        String l = label(c, pkg);
        return l.equals(pkg) ? pr.getString("label_" + pkg, pkg) : l;
    }

    public static SharedPreferences prefs(Context c) { return c.getSharedPreferences("bankmode", Context.MODE_PRIVATE); }

    public static boolean active(Context c) { return prefs(c).getBoolean("active", false); }
    public static boolean paired(Context c) { return prefs(c).getBoolean("paired", false); }
    public static void setPaired(Context c, boolean p) { prefs(c).edit().putBoolean("paired", p).apply(); }

    /** The apps the user picked in Pixel Controls (Bank mode > Apps to put away). None until picked. */
    public static Set<String> chosen(Context c) {
        return new HashSet<>(prefs(c).getStringSet("apps", new HashSet<>()));
    }

    /** The chosen apps that exist right now: installed, or put away by Bank mode (restored when it turns off).
     *  Apps uninstalled since they were picked are dropped from the saved list, so nothing stale is ever shown. */
    public static Set<String> current(Context c) {
        Set<String> removed = prefs(c).getStringSet("removed", new HashSet<>());
        Set<String> chosen = chosen(c), now = new HashSet<>();
        for (String p : chosen) if (removed.contains(p) || installed(c, p)) now.add(p);
        if (now.size() != chosen.size() && !active(c) && !BankModeService.busy) setChosen(c, now);
        return now;
    }

    public static void setChosen(Context c, Set<String> apps) { prefs(c).edit().putStringSet("apps", new HashSet<>(apps)).apply(); }

    public static boolean installed(Context c, String pkg) {
        try { c.getPackageManager().getPackageInfo(pkg, 0); return true; } catch (Exception e) { return false; }
    }

    static boolean onWifi(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        for (android.net.Network n : cm.getAllNetworks()) {
            NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return true;
        }
        return false;
    }

    /**
     * Developer options + Wireless debugging on, then connected. If it can't connect, Wireless debugging is put back
     * as it was (developer options stay on: see below). An expired pairing (Android forgets one after 7 days unused) clears "paired".
     */
    static LocalAdb open(Context c, Progress p) throws Exception {
        if (!onWifi(c)) throw new Exception("Connect to Wi-Fi first (Wireless debugging only works on Wi-Fi)");
        ContentResolver r = c.getContentResolver();
        int wifiBefore = Settings.Global.getInt(r, "adb_wifi_enabled", 0);
        p.step("Opening a debugging connection…");
        log(c, "opening connection");
        Settings.Global.putInt(r, "development_settings_enabled", 1);
        Settings.Global.putInt(r, "adb_wifi_enabled", 1);
        LocalAdb adb = LocalAdb.get(c);
        Exception last = null;
        for (int i = 0; i < 3; i++) {
            try {
                if (adb.connectLocal(c)) return adb;
            } catch (io.github.muntashirakon.adb.AdbPairingRequiredException
                     | io.github.muntashirakon.adb.AdbAuthenticationFailedException e) {
                setPaired(c, false);
                last = new Exception("The setup has expired (Android forgets it after 7 days unused). "
                        + "Open Pixel Controls > Bank mode > Set up, then try again");
                break;
            } catch (Exception e) { last = e; Thread.sleep(1000); }
        }
        // Wireless debugging back as it was. Developer options are never switched off from a value read here: Android
        // reports them (and USB debugging) as off to apps even when they're on, and switching them off ends USB debugging.
        Settings.Global.putInt(r, "adb_wifi_enabled", wifiBefore);
        log(c, "connection failed: " + (last == null ? "-" : last.getMessage()));
        throw last != null ? last : new Exception("Couldn't connect to Wireless debugging. If Android asked "
                + "\"Allow wireless debugging on this network?\", tap Allow and try again");
    }

    /** Bank mode on. Throws with a readable message if something stopped it (nothing half-done is left hidden). */
    public static void on(Context c, Progress p) throws Exception { on(c, p, true); }

    /** settings=false: apps only (USB test: leaves debugging on). */
    public static void on(Context c, Progress p, boolean settings) throws Exception {
        SharedPreferences pr = prefs(c);
        // Shizuku last: when it's the connection, putting it away ends the connection.
        List<String> apps = new ArrayList<>(chosen(c));
        apps.sort((a, b) -> Boolean.compare(a.equals(ShizukuShell.PKG), b.equals(ShizukuShell.PKG)));
        apps.removeIf(pkg -> !installed(c, pkg));
        Set<String> earlier = putAway(c);   // still away from an Off with no Wi-Fi: stays listed for the next Off
        List<String> removed = new ArrayList<>();
        // Wireless debugging as it was before Bank mode opened its own connection (restored by off()).
        int wifiBefore = Settings.Global.getInt(c.getContentResolver(), "adb_wifi_enabled", 0);
        if (!apps.isEmpty()) {
            Sh adb = shell(c, p);
            try {
                for (String pkg : apps) {
                    p.step("Putting away " + label(c, pkg) + "…");
                    String dir = DIR + "/" + pkg;
                    // One command for the whole step: copy the install files, then put the app away.
                    String out = adb.run("p=$(pm path " + pkg + " | sed 's/^package://'); [ -n \"$p\" ] || { echo NOPATH; exit; }; "
                            + "rm -rf " + dir + " && mkdir -p " + dir + " && cp $p " + dir + "/ && echo COPIED; "
                            + "pm list packages -i " + pkg + " | grep \"^package:" + pkg + " \"", 180);
                    log(c, pkg + ": " + out.replace('\n', ' '));
                    if (out.contains("NOPATH")) continue;
                    if (!out.contains("COPIED")) throw new Exception("Couldn't keep a copy of " + label(c, pkg));
                    String installer = out.contains("installer=") ? out.replaceAll("(?s).*installer=([^\\s]*).*", "$1") : "";
                    pr.edit().putString("installer_" + pkg, installer).putString("label_" + pkg, label(c, pkg)).commit();
                    String un;
                    try { un = adb.run("pm uninstall -k --user 0 " + pkg, 60); }
                    catch (Exception e) { un = String.valueOf(e.getMessage()); }
                    // Shizuku putting itself away can end the connection before "Success" is read: check the result.
                    if (!un.contains("Success")) { Thread.sleep(1500); if (!installed(c, pkg)) un = "Success (checked)"; }
                    log(c, pkg + " put away: " + un);
                    if (!un.contains("Success")) throw new Exception("Android didn't put away " + label(c, pkg) + ": " + un);
                    removed.add(pkg);
                }
            } catch (Exception e) {
                // Undo what was done so far, then report. Anything that didn't come back stays listed for "off".
                List<String> stuck = new ArrayList<>();
                for (String pkg : removed) if (!restoreOne(c, adb, pr, pkg)) stuck.add(pkg);
                removed.clear();
                removed.addAll(stuck);
                if (!stuck.isEmpty()) pr.edit().putBoolean("active", true).commit();   // tile stays lit: tap to retry
                // Debugging back as it was (Bank mode didn't get to switch things off).
                Settings.Global.putInt(c.getContentResolver(), "adb_wifi_enabled", wifiBefore);
                throw e;
            } finally {
                Set<String> all = new HashSet<>(earlier);
                all.addAll(removed);
                pr.edit().putStringSet("removed", all).commit();
                adb.close();
            }
        }
        removed.addAll(earlier);
        WifiWait.unregister(c);
        p.step("Switching off developer options and accessibility…");
        pr.edit().putBoolean("active", true).putStringSet("removed", new HashSet<>(removed)).commit();
        log(c, "on: put away " + removed);
        if (!settings) return;
        DevMode.off(c);   // accessibility, Wireless + USB debugging, developer options
        DevMode.prefs(c).edit().putInt("adb_wifi_enabled", wifiBefore).commit();
        Log.i(TAG, "on: removed " + removed);
    }

    /** Bank mode off: apps back (same data, same installer label), settings back. */
    public static String off(Context c, Progress p) throws Exception { return off(c, p, true); }

    /** Returns what to tell the user, or null for the usual "apps and settings are back". */
    public static String off(Context c, Progress p, boolean settings) throws Exception {
        SharedPreferences pr = prefs(c);
        Set<String> removed = putAway(c);
        Set<String> failed = new HashSet<>();
        if (!removed.isEmpty()) {
            Sh adb;
            try { adb = shell(c, p); }
            catch (Exception e) {
                // No Wi-Fi (and no Shizuku, which is usually one of the apps put away): settings back now, apps on the
                // next Wi-Fi by themselves (WifiWait). Bank mode counts as off; the tile can still be tapped to retry.
                log(c, "off: no connection (" + e.getMessage() + "), apps " + removed + " come back on Wi-Fi");
                if (settings && active(c)) {
                    boolean wasWifiAdb = DevMode.prefs(c).getInt("adb_wifi_enabled", 0) == 1;
                    if (DevMode.active(c)) DevMode.on(c);
                    if (!wasWifiAdb) Settings.Global.putInt(c.getContentResolver(), "adb_wifi_enabled", 0);
                }
                pr.edit().putBoolean("active", false).commit();
                WifiWait.register(c);
                return "Bank mode off. " + String.join(", ", AppGroups.names(c, removed)) + " come back by themselves next time you're on Wi-Fi";
            }
            try {
                for (String pkg : removed) {
                    p.step("Bringing back " + pr.getString("label_" + pkg, pkg) + "…");
                    if (!restoreOne(c, adb, pr, pkg)) failed.add(pkg);
                }
            } finally {
                adb.close();
            }
        }
        pr.edit().putStringSet("removed", failed).commit();
        log(c, "off: brought back " + removed + (failed.isEmpty() ? "" : ", failed " + failed));
        if (failed.isEmpty()) WifiWait.unregister(c);
        String back = removed.contains(ShizukuShell.PKG) && !failed.contains(ShizukuShell.PKG)
                ? "Bank mode off: apps are back. Open Shizuku and tap Start" : null;
        if (!settings) {
            if (!failed.isEmpty()) throw new Exception("Couldn't bring back: " + failed);
            pr.edit().putBoolean("active", false).commit();
            return back;
        }
        boolean wasWifiAdb = DevMode.prefs(c).getInt("adb_wifi_enabled", 0) == 1;
        // Settings back only if Bank mode switched them off (not after an "on" that stopped half-way).
        if (DevMode.active(c)) DevMode.on(c);    // accessibility, developer options, USB debugging back
        if (!wasWifiAdb) Settings.Global.putInt(c.getContentResolver(), "adb_wifi_enabled", 0);
        if (!failed.isEmpty()) throw new Exception("Couldn't bring back: " + failed + " (tap Bank mode again on Wi-Fi to retry)");
        pr.edit().putBoolean("active", false).commit();
        Log.i(TAG, "off: restored " + removed);
        return back;
    }

    static boolean restoreOne(Context c, Sh adb, SharedPreferences pr, String pkg) {
        try {
            String dir = DIR + "/" + pkg;
            String installer = pr.getString("installer_" + pkg, "");
            String opt = installer.isEmpty() || installer.equals("null") ? "" : " -i " + installer;
            String r = adb.run("pm install -r -d" + opt + " $(ls " + dir + "/*.apk)", 240);
            log(c, pkg + " back: " + r);
            if (!r.contains("Success")) {
                Log.w(TAG, "restore " + pkg + ": " + r.trim());
                return false;
            }
            adb.run("rm -rf " + dir, 30);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "restore " + pkg, e);
            return false;
        }
    }

    /** Progress log (files/bankmode.log), newest last, kept short. */
    static synchronized void log(Context c, String line) {
        Log.i(TAG, line);
        try {
            java.io.File f = new java.io.File(c.getFilesDir(), "bankmode.log");
            if (f.length() > 64_000) f.delete();
            try (java.io.FileWriter w = new java.io.FileWriter(f, true)) {
                w.write(new java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.ROOT).format(new java.util.Date()) + " " + line + "\n");
            }
        } catch (java.io.IOException ignored) { }
    }

    static String label(Context c, String pkg) {
        try { return String.valueOf(c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(pkg, 0))); }
        catch (Exception e) { return pkg; }
    }
}
