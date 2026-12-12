package com.pixelcontrols.bank;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.util.Log;

/**
 * Bank mode was turned off with no Wi-Fi, so its apps (e.g. Shizuku) are still put away. Android wakes this receiver
 * when a Wi-Fi network connects; it then brings them back (same path as tapping Bank mode). Re-registered after a
 * restart by BootReceiver; removed once everything is back.
 */
public class WifiWait extends BroadcastReceiver {
    private static final String TAG = "BankMode";

    private static PendingIntent pi(Context c) {
        return PendingIntent.getBroadcast(c, 77, new Intent(c, WifiWait.class), PendingIntent.FLAG_UPDATE_CURRENT);
    }

    public static void register(Context ctx) {
        Context c = ctx.getApplicationContext();
        try {
            NetworkRequest r = new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build();
            c.getSystemService(ConnectivityManager.class).registerNetworkCallback(r, pi(c));
        } catch (RuntimeException e) { Log.w(TAG, "WifiWait register failed", e); }
    }

    public static void unregister(Context ctx) {
        Context c = ctx.getApplicationContext();
        try { c.getSystemService(ConnectivityManager.class).unregisterNetworkCallback(pi(c)); }
        catch (RuntimeException ignored) { }
    }

    @Override
    public void onReceive(Context c, Intent i) {
        if (!BankMode.pendingRestore(c)) { unregister(c); return; }
        if (BankModeService.busy) return;
        BankMode.log(c, "Wi-Fi connected: bringing back " + BankMode.putAway(c));
        BankModeService.toggle(c);   // not active + apps away = bring them back
    }
}
