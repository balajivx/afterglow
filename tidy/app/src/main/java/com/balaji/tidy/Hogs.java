package com.balaji.tidy;

import android.app.usage.NetworkStats;
import android.app.usage.NetworkStatsManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.os.Process;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Data hogs: apps that moved the most data in the background (not on screen) in the last 24 hours, Wi-Fi and
 * mobile. A big background upload or download keeps the radios busy and drains the battery (on the Pixel on
 * 2026-11-24: WhatsApp's chat backup sent 1.3 GB overnight). Needs usage access. Blocking.
 */
final class Hogs {
    static final long MIN = 50L << 20;   // shown from 50 MB

    static final class Hog {
        String pkg;
        long up, down;
        long total() { return up + down; }
    }

    static List<Hog> run(Context c) {
        Map<Integer, Hog> byUid = new HashMap<>();
        long now = System.currentTimeMillis(), from = now - Scan.DAY;
        try {
            NetworkStatsManager nsm = c.getSystemService(NetworkStatsManager.class);
            for (int type : new int[]{ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE}) {
                NetworkStats s = nsm.querySummary(type, null, from, now);
                NetworkStats.Bucket b = new NetworkStats.Bucket();
                while (s.hasNextBucket()) {
                    s.getNextBucket(b);
                    if (b.getState() == NetworkStats.Bucket.STATE_FOREGROUND || b.getUid() < Process.FIRST_APPLICATION_UID) continue;
                    Hog h = byUid.get(b.getUid());
                    if (h == null) { h = new Hog(); byUid.put(b.getUid(), h); }
                    h.up += b.getTxBytes();
                    h.down += b.getRxBytes();
                }
                s.close();
            }
        } catch (Exception e) {
            return new ArrayList<>();
        }
        PackageManager pm = c.getPackageManager();
        List<Hog> out = new ArrayList<>();
        for (Map.Entry<Integer, Hog> e : byUid.entrySet()) {
            if (e.getValue().total() < MIN) continue;
            String[] pk = pm.getPackagesForUid(e.getKey());
            if (pk == null || pk.length == 0 || pk[0].equals(c.getPackageName())) continue;
            e.getValue().pkg = pk[0];
            out.add(e.getValue());
        }
        out.sort((a, b) -> Long.compare(b.total(), a.total()));
        return out;
    }

    /** What to do about it, for the apps that usually cause it. */
    static String tip(Hog h) {
        boolean up = h.up > h.down;
        switch (h.pkg) {
            case "com.whatsapp":
            case "com.whatsapp.w4b":
                return up ? "Its chat backup. WhatsApp → Settings → Chats → Chat backup: Back up to Google Drive → Weekly, "
                        + "and turn off Include videos." : "Media downloads. WhatsApp → Settings → Storage and data → "
                        + "Media auto-download: photos only, or nothing on mobile data.";
            case "com.google.android.apps.photos":
                return "Photo backup. Photos → your profile → Photos settings → Backup: back up on Wi-Fi only, "
                        + "or pause it while battery is low.";
            case "com.google.android.apps.docs":
                return "Drive syncing files. Open Drive → Settings → Data usage: transfer files only over Wi-Fi.";
            case "org.telegram.messenger":
                return "Media auto-download. Telegram → Settings → Data and Storage → Automatic media download.";
            case "com.android.vending":
                return "App updates. Play Store → Settings → Network preferences → Auto-update apps: over Wi-Fi only.";
            default:
                return up ? "Uploading in the background. Restrict it if it doesn't need to (App battery usage → Restricted)."
                        : "Downloading in the background. Restrict it if it doesn't need to (App battery usage → Restricted).";
        }
    }
}
