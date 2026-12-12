package com.pixelcontrols;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.os.SystemClock;
import android.telephony.CellSignalStrength;
import android.telephony.CellSignalStrengthLte;
import android.telephony.CellSignalStrengthNr;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Low signal's own record (2.11, 2026-11-29), so "did it help?" has an answer after the phone's logs roll over.
 * Each run is one JSON object in files/lowsignal_runs.json (the last 7 days, at most 60 runs), with three moments:
 * "before" (just before it switches anything), "during" (20 s after ON) and "after" (at OFF). A moment holds the time,
 * the network in use (wifi / cell / none), the mobile signal level 0-4 and whether that is 5G or 4G, Wi-Fi's level,
 * the app on screen, and a connection test: two tries at Google's connectivity check (a 204 reply, a few hundred bytes),
 * the best time in ms, or -1 when both fail. The probe is the app's own traffic, so it goes outside the filter.
 *
 * Also decides the 4G lock: [strong5g] is true when the phone is on 5G at good or great signal; then the lock is
 * skipped (moving off a strong 5G only slows things, seen 29 Nov), else 4G stops it hunting a weak 5G.
 */
public final class LowSignalLog {
    private static final String TAG = "LowSignalLog";
    private static final String FILE = "lowsignal_runs.json";
    private static final long KEEP_MS = 7 * 24 * 3600_000L;
    private static final int MAX_RUNS = 60;
    private static final String PROBE = "https://connectivitycheck.gstatic.com/generate_204";

    private LowSignalLog() {}

    /** One moment: network, signal, app on screen, connection test. Blocks for the probe (at most ~2 x 3 s). */
    static JSONObject moment(Context c, boolean probe) {
        return moment(c, probe, false);
    }

    /** [quick]: one try with a shorter timeout, for "before", which runs ahead of switching anything on. */
    static JSONObject moment(Context c, boolean probe, boolean quick) {
        JSONObject m = new JSONObject();
        try {
            m.put("t", System.currentTimeMillis());
            m.put("net", transport(c));
            Cell cell = cell(c);
            m.put("cell", cell.level);
            m.put("rat", cell.rat);
            m.put("wifi", wifiLevel(c));
            String app = onScreen(c);
            if (app != null) m.put("app", app);
            if (probe) m.put("ms", probe(quick ? 1 : 2, quick ? 2500 : 3000));
        } catch (Exception e) {
            Log.w(TAG, "moment", e);
        }
        return m;
    }

    /** The mobile signal: level 0-4 (-1 unknown) and "5G" / "4G" / "" for the strongest cell reported. */
    static final class Cell {
        int level = -1;
        String rat = "";
    }

    static Cell cell(Context c) {
        Cell out = new Cell();
        try {
            TelephonyManager tm = c.getSystemService(TelephonyManager.class);
            SignalStrength ss = tm == null ? null : tm.getSignalStrength();
            if (ss == null) return out;
            int nr = -1, lte = -1;
            for (CellSignalStrength s : ss.getCellSignalStrengths()) {
                if (s instanceof CellSignalStrengthNr) nr = Math.max(nr, s.getLevel());
                else if (s instanceof CellSignalStrengthLte) lte = Math.max(lte, s.getLevel());
            }
            if (nr >= 0) {
                out.level = nr;
                out.rat = "5G";
            } else if (lte >= 0) {
                out.level = lte;
                out.rat = "4G";
            } else {
                out.level = ss.getLevel();
            }
        } catch (Exception e) {
            Log.w(TAG, "cell", e);
        }
        return out;
    }

    /** On 5G at good or great signal (level 3-4): the 4G lock would only slow things down. */
    public static boolean strong5g(Context c) {
        Cell cell = cell(c);
        return "5G".equals(cell.rat) && cell.level >= 3;
    }

    private static String transport(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        Network n = cm == null ? null : cm.getActiveNetwork();
        NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
        if (nc == null) return "none";
        if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "wifi";
        if (nc.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return "cell";
        // behind our own VPN: say what's underneath
        for (Network u : cm.getAllNetworks()) {
            NetworkCapabilities x = cm.getNetworkCapabilities(u);
            if (x == null || x.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    || !x.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) continue;
            if (x.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "wifi";
            if (x.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return "cell";
        }
        return "other";
    }

    private static int wifiLevel(Context c) {
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && nc.getTransportInfo() instanceof WifiInfo) {
                    int rssi = ((WifiInfo) nc.getTransportInfo()).getRssi();
                    android.net.wifi.WifiManager wm = c.getSystemService(android.net.wifi.WifiManager.class);
                    return wm == null ? -1 : wm.calculateSignalLevel(rssi);
                }
            }
        } catch (Exception ignored) {
        }
        return -1;
    }

    /** The app most recently brought to the screen in the last 10 minutes (usage access, granted by install.sh). */
    private static String onScreen(Context c) {
        try {
            UsageStatsManager um = c.getSystemService(UsageStatsManager.class);
            long now = System.currentTimeMillis();
            UsageEvents ev = um.queryEvents(now - 600_000L, now);
            UsageEvents.Event e = new UsageEvents.Event();
            String last = null;
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e);
                if (e.getEventType() == UsageEvents.Event.ACTIVITY_RESUMED) last = e.getPackageName();
            }
            return last;
        } catch (Exception ex) {
            return null;
        }
    }

    /** Best of [tries] at the connectivity check, in ms; -1 when all fail. */
    private static long probe(int tries, int timeoutMs) {
        long best = -1;
        for (int i = 0; i < tries; i++) {
            long t0 = SystemClock.elapsedRealtime();
            HttpURLConnection h = null;
            try {
                h = (HttpURLConnection) new URL(PROBE).openConnection();
                h.setConnectTimeout(timeoutMs);
                h.setReadTimeout(timeoutMs);
                h.setUseCaches(false);
                h.setInstanceFollowRedirects(false);
                int code = h.getResponseCode();
                long ms = SystemClock.elapsedRealtime() - t0;
                if (code == 204 && (best < 0 || ms < best)) best = ms;
            } catch (IOException ignored) {
                // a failed try; the other may still work
            } finally {
                if (h != null) h.disconnect();
            }
        }
        return best;
    }

    // ---- the runs

    /** Low signal ON: starts a run with its "before" moment and how the 4G lock was decided. */
    static synchronized void started(Context c, JSONObject before, String lock) {
        try {
            JSONArray runs = load(c);
            JSONObject r = new JSONObject();
            r.put("on", before.optLong("t", System.currentTimeMillis()));
            r.put("before", before);
            r.put("lock", lock);
            runs.put(r);
            save(c, runs);
        } catch (Exception e) {
            Log.w(TAG, "started", e);
        }
    }

    /** Adds [key] ("during" / "after") to the newest run that doesn't have it yet. */
    static synchronized void add(Context c, String key, JSONObject m) {
        try {
            JSONArray runs = load(c);
            for (int i = runs.length() - 1; i >= 0; i--) {
                JSONObject r = runs.getJSONObject(i);
                if (r.has("after")) break;           // the newest run is finished: nothing open
                if (!r.has(key)) {
                    r.put(key, m);
                    if ("after".equals(key)) r.put("off", m.optLong("t", System.currentTimeMillis()));
                    save(c, runs);
                    return;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "add", e);
        }
    }

    public static synchronized List<JSONObject> runs(Context c) {
        List<JSONObject> out = new ArrayList<>();
        try {
            JSONArray a = load(c);
            for (int i = 0; i < a.length(); i++) out.add(a.getJSONObject(i));
        } catch (Exception ignored) {
        }
        return out;
    }

    private static JSONArray load(Context c) {
        File f = new File(c.getFilesDir(), FILE);
        if (!f.exists()) return new JSONArray();
        try {
            return new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private static void save(Context c, JSONArray runs) throws Exception {
        long cutoff = System.currentTimeMillis() - KEEP_MS;
        JSONArray kept = new JSONArray();
        int start = Math.max(0, runs.length() - MAX_RUNS);
        for (int i = start; i < runs.length(); i++) {
            JSONObject r = runs.getJSONObject(i);
            if (r.optLong("on") >= cutoff) kept.put(r);
        }
        File f = new File(c.getFilesDir(), FILE), tmp = new File(c.getFilesDir(), FILE + ".tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            o.write(kept.toString().getBytes(StandardCharsets.UTF_8));
        }
        if (!tmp.renameTo(f)) throw new IOException("rename");
    }

    // ---- words for the card

    /** One run in a line or two, e.g. "Today 16:39 · 3 min · on super.money\n5G good, lock skipped · 210 ms → 180 ms → 150 ms". */
    public static String describe(Context c, JSONObject r) {
        JSONObject b = r.optJSONObject("before"), d = r.optJSONObject("during"), a = r.optJSONObject("after");
        StringBuilder s = new StringBuilder(when(r.optLong("on")));
        long off = r.optLong("off", 0);
        if (off > 0) s.append(" · ").append(duration(off - r.optLong("on"))); else s.append(" · still on");
        String app = b == null ? null : b.optString("app", null);
        if (app != null) s.append(" · ").append(label(c, app));
        s.append('\n');
        if (b != null) s.append(network(b));
        String lock = r.optString("lock", "");
        if ("skipped".equals(lock)) s.append(", 4G lock skipped (5G strong)");
        else if ("on".equals(lock)) s.append(", 4G lock on");
        s.append(" · ").append(ms(b)).append(" → ").append(ms(d));
        if (a != null) s.append(" → ").append(ms(a)).append(" at off");
        return s.toString();
    }

    /** A short verdict over the runs that have a before and a during test. */
    public static String verdict(List<JSONObject> runs) {
        int better = 0, worse = 0, same = 0, n = 0;
        for (JSONObject r : runs) {
            JSONObject b = r.optJSONObject("before"), d = r.optJSONObject("during");
            if (b == null || d == null) continue;
            long x = b.optLong("ms", -1), y = d.optLong("ms", -1);
            n++;
            if (x < 0 && y >= 0) better++;
            else if (x >= 0 && y < 0) worse++;
            else if (x < 0) same++;
            else if (y < x * 0.8) better++;
            else if (y > x * 1.25) worse++;
            else same++;
        }
        if (n == 0) return "";
        return String.format(Locale.US, "Last %d run%s: %d faster, %d about the same, %d slower (connection test 20 s after ON)",
                n, n == 1 ? "" : "s", better, same, worse);
    }

    private static String network(JSONObject m) {
        String net = m.optString("net");
        int cell = m.optInt("cell", -1);
        String rat = m.optString("rat");
        String sig = cell < 0 ? "no signal" : (rat.isEmpty() ? "" : rat + " ") + LEVELS[Math.min(4, cell)];
        if ("wifi".equals(net)) return "Wi-Fi " + (m.optInt("wifi", -1) >= 0 ? LEVELS[Math.min(4, m.optInt("wifi"))] : "") + " (mobile " + sig + ")";
        if ("none".equals(net)) return "No connection (mobile " + sig + ")";
        return "Mobile " + sig;
    }

    private static final String[] LEVELS = {"none", "poor", "moderate", "good", "great"};

    private static String ms(JSONObject m) {
        if (m == null || !m.has("ms")) return "…";
        long v = m.optLong("ms", -1);
        return v < 0 ? "failed" : v + " ms";
    }

    private static String when(long t) {
        Calendar now = Calendar.getInstance(), c = Calendar.getInstance();
        c.setTimeInMillis(t);
        String hm = String.format(Locale.US, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
        int days = now.get(Calendar.DAY_OF_YEAR) - c.get(Calendar.DAY_OF_YEAR) + 365 * (now.get(Calendar.YEAR) - c.get(Calendar.YEAR));
        if (days == 0) return "Today " + hm;
        if (days == 1) return "Yesterday " + hm;
        return String.format(Locale.US, "%d/%d %s", c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1, hm);
    }

    private static String duration(long ms) {
        long s = Math.max(0, ms / 1000);
        if (s < 60) return s + " s";
        return (s + 30) / 60 + " min";
    }

    private static String label(Context c, String pkg) {
        try {
            return c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return pkg;
        }
    }
}
