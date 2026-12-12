package com.balaji.tidy;

import android.app.admin.DevicePolicyManager;
import android.app.usage.StorageStats;
import android.app.usage.StorageStatsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.Process;
import android.os.storage.StorageManager;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One look at the phone's installed apps: when each was last opened, whether it may run in the background
 * unchecked (exempt from battery optimisation), how long it ran in the background in the last day, its size and
 * cache, where it came from, and what risky access it holds. Read-only. Blocking: call off the main thread.
 */
final class Scan {
    static final long DAY = 24 * 3600_000L;

    static final class App {
        String pkg, label, installer;
        boolean system, fromPlay, exempt;
        long lastUsed;          // ms, 0 = not opened in the last 90 days (as far back as Android keeps)
        long backgroundMs;      // foreground-service time in the last 24 h: work done while you weren't in it
        long sizeBytes, cacheBytes;
        final List<String> risks = new ArrayList<>();
    }

    final List<App> apps = new ArrayList<>();
    boolean usageAccess;
    long freeBytes, totalBytes;

    static Scan run(Context c) {
        Scan s = new Scan();
        PackageManager pm = c.getPackageManager();
        long now = System.currentTimeMillis();
        UsageStatsManager usm = c.getSystemService(UsageStatsManager.class);
        Map<String, UsageStats> season = usm.queryAndAggregateUsageStats(now - 90 * DAY, now);
        Map<String, Long> bg = backgroundRun(usm, now - DAY, now);
        s.usageAccess = !season.isEmpty();
        PowerManager power = c.getSystemService(PowerManager.class);
        StorageStatsManager storage = c.getSystemService(StorageStatsManager.class);
        try {
            s.totalBytes = storage.getTotalBytes(StorageManager.UUID_DEFAULT);
            s.freeBytes = storage.getFreeBytes(StorageManager.UUID_DEFAULT);
        } catch (Exception ignored) {
        }

        Set<String> accessibility = packagesIn(Settings.Secure.getString(c.getContentResolver(), "enabled_accessibility_services"));
        Set<String> listeners = packagesIn(Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners"));
        Set<String> admins = new HashSet<>();
        List<ComponentName> active = c.getSystemService(DevicePolicyManager.class).getActiveAdmins();
        if (active != null) for (ComponentName a : active) admins.add(a.getPackageName());

        for (PackageInfo p : pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)) {
            ApplicationInfo ai = p.applicationInfo;
            if (ai == null || p.packageName.equals(c.getPackageName())) continue;
            boolean system = (ai.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
            if (system) continue; // the phone's own apps: not ours to judge here
            if (pm.getLaunchIntentForPackage(p.packageName) == null && !admins.contains(p.packageName)) continue; // helpers with no icon
            App a = new App();
            a.pkg = p.packageName;
            a.label = String.valueOf(ai.loadLabel(pm));
            a.installer = installer(pm, a.pkg);
            a.fromPlay = "com.android.vending".equals(a.installer);
            a.exempt = power.isIgnoringBatteryOptimizations(a.pkg);
            UsageStats u = season.get(a.pkg);
            a.lastUsed = u == null ? 0 : u.getLastTimeUsed();
            if (a.lastUsed > 0 && a.lastUsed < p.firstInstallTime) a.lastUsed = 0;
            Long b = bg.get(a.pkg);
            a.backgroundMs = b == null ? 0 : b;
            try {
                StorageStats st = storage.queryStatsForPackage(StorageManager.UUID_DEFAULT, a.pkg, Process.myUserHandle());
                a.sizeBytes = st.getAppBytes() + st.getDataBytes();
                a.cacheBytes = st.getCacheBytes();
            } catch (Exception ignored) {
                // no usage access yet
            }
            if (accessibility.contains(a.pkg)) a.risks.add("can see and control the screen (accessibility)");
            if (listeners.contains(a.pkg)) a.risks.add("reads all notifications, OTPs included");
            if (admins.contains(a.pkg)) a.risks.add("device administrator");
            if (!pm.queryIntentServices(new Intent("android.net.VpnService").setPackage(a.pkg), 0).isEmpty()) {
                a.risks.add("VPN: can route all your internet traffic");
            }
            if (granted(p, "android.permission.READ_SMS")) a.risks.add("reads SMS");
            if (granted(p, "android.permission.READ_CONTACTS")) a.risks.add("reads contacts");
            if (granted(p, "android.permission.ACCESS_FINE_LOCATION")) a.risks.add("precise location");
            if (granted(p, "android.permission.RECORD_AUDIO")) a.risks.add("microphone");
            if (requested(p, "android.permission.REQUEST_INSTALL_PACKAGES") && pmCanInstall(c, a.pkg)) a.risks.add("can install other apps");
            if (requested(p, "android.permission.SYSTEM_ALERT_WINDOW")) a.risks.add("draws over other apps");
            s.apps.add(a);
        }
        return s;
    }

    /**
     * Time each app ran a background service while none of its screens showed, in [from, to], from usage events.
     * (The daily totals Android aggregates can span more than 24 hours: "33 h today" was wrong.)
     */
    static Map<String, Long> backgroundRun(UsageStatsManager usm, long from, long to) {
        Map<String, Long> out = new java.util.HashMap<>(), last = new java.util.HashMap<>();
        Map<String, Boolean> svc = new java.util.HashMap<>(), vis = new java.util.HashMap<>();
        try {
            android.app.usage.UsageEvents ev = usm.queryEvents(from - 6 * 3600_000L, to);
            android.app.usage.UsageEvents.Event e = new android.app.usage.UsageEvents.Event();
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e);
                int t = e.getEventType();
                if (t != 1 && t != 2 && t != 23 && t != 19 && t != 20) continue;
                String p = e.getPackageName();
                long ts = Math.max(from, Math.min(to, e.getTimeStamp()));
                Long l = last.get(p);
                if (l != null && ts > l && Boolean.TRUE.equals(svc.get(p)) && !Boolean.TRUE.equals(vis.get(p))) out.merge(p, ts - l, Long::sum);
                last.put(p, ts);
                if (t == 19) svc.put(p, true); else if (t == 20) svc.put(p, false);
                else if (t == 1) vis.put(p, true); else vis.put(p, false);
            }
            for (Map.Entry<String, Boolean> s : svc.entrySet()) {
                Long l = last.get(s.getKey());
                if (s.getValue() && l != null && to > l && !Boolean.TRUE.equals(vis.get(s.getKey()))) out.merge(s.getKey(), to - l, Long::sum);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static Set<String> packagesIn(String components) {
        Set<String> out = new HashSet<>();
        if (components == null) return out;
        for (String c : components.split(":")) {
            int slash = c.indexOf('/');
            if (slash > 0) out.add(c.substring(0, slash));
        }
        return out;
    }

    private static String installer(PackageManager pm, String pkg) {
        try {
            if (Build.VERSION.SDK_INT >= 30) return pm.getInstallSourceInfo(pkg).getInstallingPackageName();
            return pm.getInstallerPackageName(pkg);
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean requested(PackageInfo p, String perm) {
        if (p.requestedPermissions == null) return false;
        for (String r : p.requestedPermissions) if (r.equals(perm)) return true;
        return false;
    }

    private static boolean granted(PackageInfo p, String perm) {
        if (p.requestedPermissions == null) return false;
        for (int i = 0; i < p.requestedPermissions.length; i++) {
            if (p.requestedPermissions[i].equals(perm)
                    && (p.requestedPermissionsFlags[i] & PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0) return true;
        }
        return false;
    }

    /** "Install unknown apps" is an app-op the user turns on per app; it's only a risk when on. */
    private static boolean pmCanInstall(Context c, String pkg) {
        try {
            int uid = c.getPackageManager().getApplicationInfo(pkg, 0).uid;
            android.app.AppOpsManager ops = c.getSystemService(android.app.AppOpsManager.class);
            return ops.unsafeCheckOpNoThrow("android:request_install_packages", uid, pkg) == android.app.AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }
}
