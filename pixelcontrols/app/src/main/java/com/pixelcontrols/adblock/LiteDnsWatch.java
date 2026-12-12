package com.pixelcontrols.adblock;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.util.Log;

import com.pixelcontrols.SecureSettings;

import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Lite adblock watchdog, no helper daemon. Woken (with the app closed) when a network becomes available (a
 * PendingIntent network callback; Android sends these only for new networks, which is when a DoT-blocking network
 * shows up) and by an inexact ~15 min alarm for a network that breaks while connected. Both re-armed after a
 * restart by BootReceiver. If the strict
 * AdGuard Private DNS that WE set can't be reached on a network (login-page Wi-Fi, a network blocking port 853),
 * Android has no fallback and shows "Private DNS server cannot be accessed": switch to Automatic (two failed checks
 * 15 s apart). Later, on a network where AdGuard DNS answers over TLS, switch Lite back on by itself.
 * Never touches a strict DNS the user set.
 */
public class LiteDnsWatch extends BroadcastReceiver {
    private static final String TAG = "LiteDnsWatch";

    private static PendingIntent pi(Context c) {
        return PendingIntent.getBroadcast(c, 41, new Intent(c, LiteDnsWatch.class), PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static PendingIntent alarmPi(Context c) {
        return PendingIntent.getBroadcast(c, 42, new Intent(c, LiteDnsWatch.class).setAction("check"), PendingIntent.FLAG_UPDATE_CURRENT);
    }

    public static void register(Context ctx) {
        Context c = ctx.getApplicationContext();
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            NetworkRequest r = new NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build();
            cm.registerNetworkCallback(r, pi(c));
        } catch (RuntimeException e) {
            Log.w(TAG, "register failed", e);
        }
        try {
            android.app.AlarmManager am = c.getSystemService(android.app.AlarmManager.class);
            am.setInexactRepeating(android.app.AlarmManager.ELAPSED_REALTIME,
                    android.os.SystemClock.elapsedRealtime() + android.app.AlarmManager.INTERVAL_FIFTEEN_MINUTES,
                    android.app.AlarmManager.INTERVAL_FIFTEEN_MINUTES, alarmPi(c));
        } catch (RuntimeException e) {
            Log.w(TAG, "alarm failed", e);
        }
    }

    public static void unregister(Context ctx) {
        Context c = ctx.getApplicationContext();
        try {
            c.getSystemService(ConnectivityManager.class).unregisterNetworkCallback(pi(c));
        } catch (RuntimeException ignored) {
        }
        try {
            c.getSystemService(android.app.AlarmManager.class).cancel(alarmPi(c));
        } catch (RuntimeException ignored) {
        }
    }

    /**
     * A network where our strict Private DNS fails: has internet capability but Android couldn't validate it.
     * All networks are checked, not only the default one: when Wi-Fi fails validation Android keeps mobile data
     * as the default, so the broken office Wi-Fi was invisible to a default-network-only check.
     */
    static Network brokenNetwork(Context c) {
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                LinkProperties lp = cm.getLinkProperties(n);
                if (nc == null || lp == null || lp.getPrivateDnsServerName() == null) continue;
                if (nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        && !nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return n;
            }
        } catch (RuntimeException ignored) {
        }
        return null;
    }

    /** Can the default network reach AdGuard DNS-over-TLS (port 853)? Decides whether Lite can come back. */
    static boolean dotReachable(Context c) {
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            Network n = cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            if (nc == null || !nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    || nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)) return false;
            // Wi-Fi joined but mobile still the default (Wi-Fi not validated yet): judge the Wi-Fi, not mobile data,
            // or Lite would come back on and break that Wi-Fi again.
            if (!nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                for (Network o : cm.getAllNetworks()) {
                    NetworkCapabilities oc = cm.getNetworkCapabilities(o);
                    if (oc != null && oc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                            && oc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false;
                }
            }
            for (java.net.InetAddress a : n.getAllByName(SecureSettings.LITE_HOST)) {
                try (Socket s = n.getSocketFactory().createSocket()) {
                    s.connect(new InetSocketAddress(a, 853), 4000);
                    javax.net.ssl.SSLSocket t = (javax.net.ssl.SSLSocket) ((javax.net.ssl.SSLSocketFactory)
                            javax.net.ssl.SSLSocketFactory.getDefault()).createSocket(s, SecureSettings.LITE_HOST, 853, true);
                    t.setSoTimeout(4000);
                    t.startHandshake();   // a login page or firewall can accept TCP but never speak TLS
                    t.close();
                    return true;
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    /** Lite is wanted (adblock on, Lite mode, Low signal not holding DNS) but we fell back to Automatic. */
    static boolean waitingToResume(Context c) {
        return SecureSettings.liteFellBack(c) && Adblock.wantedOn(c)
                && Adblock.MODE_DNS.equals(Adblock.mode(c)) && !com.pixelcontrols.LowSignal.isActive(c);
    }

    @Override
    public void onReceive(Context ctx, Intent intent) {
        final Context c = ctx.getApplicationContext();
        final boolean resume = waitingToResume(c);
        if (!SecureSettings.strictByUs(c) && !resume) {
            unregister(c);   // Lite isn't on (or the user changed DNS themselves): nothing to watch
            return;
        }
        final PendingResult done = goAsync();
        new Thread(new Runnable() { @Override public void run() {
            try {
                if (resume) {
                    // Fell back earlier (office Wi-Fi etc.): back to AdGuard once this network can reach it.
                    Thread.sleep(5_000);
                    if (waitingToResume(c) && dotReachable(c) && Adblock.liteOn(c)) {
                        Log.i(TAG, "AdGuard DNS reachable again: Lite adblock back on");
                        Adblock.refreshTile(c);
                    }
                    return;
                }
                // A new network is validated a few seconds after it appears: look at 10 s, and again at 25 s.
                // No "is the internet up" test any more: behind a login page (office/hotel Wi-Fi) that test fails
                // too, so the phone stayed stuck on "Private DNS server cannot be accessed". Automatic DNS is
                // never worse than a strict DNS that doesn't work, and Lite comes back on the next good network.
                Thread.sleep(10_000);
                boolean first = SecureSettings.strictByUs(c) && brokenNetwork(c) != null;
                Thread.sleep(15_000);
                boolean second = SecureSettings.strictByUs(c) && brokenNetwork(c) != null;
                if (first && second) {
                    SecureSettings.privateDnsFix(c, true);
                    Log.i(TAG, "AdGuard DNS unreachable: Private DNS switched to Automatic");
                    Adblock.toast(c, "This Wi-Fi blocks AdGuard DNS (or needs a login): switched to Automatic DNS. Ad blocking comes back on the next network that allows it.");
                    Adblock.refreshTile(c);
                }
            } catch (InterruptedException ignored) {
            } finally {
                done.finish();
            }
        } }, "lite-dns-watch").start();
    }
}
