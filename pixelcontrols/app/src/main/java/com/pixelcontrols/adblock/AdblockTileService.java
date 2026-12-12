package com.pixelcontrols.adblock;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import java.util.Locale;

/** Quick Settings tile: tap to turn adblock on/off. Long-press opens the app's settings. */
public class AdblockTileService extends TileService {

    @Override
    public void onStartListening() {
        update();
    }

    @Override
    public void onStopListening() {
        handler.removeCallbacks(recheck);
    }

    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable recheck = this::update;
    /** Last "turn on" tap: the tile shows On · Starting… until the filter is running (or 15 s pass). */
    private static long startedAt;

    @Override
    public void onClick() {
        handler.removeCallbacks(recheck);
        if (Adblock.isActive(this) || (Adblock.wantedOn(this) && starting())) {
            startedAt = 0;
            Adblock.stop(this);
        } else if (Adblock.consentIntent(this) != null) {
            launchToggleActivity();        // first run: Android must show the VPN consent dialog
        } else {
            try {
                startedAt = android.os.SystemClock.elapsedRealtime();
                Adblock.start(this);
            } catch (IllegalStateException e) {
                launchToggleActivity();    // background-start restriction: go via an activity
            }
        }
        update();
        // The filter starts in the background: look again shortly (its own update can arrive while the panel redraws).
        handler.postDelayed(recheck, 1500);
        handler.postDelayed(recheck, 4000);
    }

    private static boolean starting() {
        return startedAt != 0 && android.os.SystemClock.elapsedRealtime() - startedAt < 15_000;
    }

    private void launchToggleActivity() {
        com.pixelcontrols.TileLaunch.open(this, new Intent(this, ToggleAdblockActivity.class)
                .putExtra(ToggleAdblockActivity.EXTRA_FORCE_ON, true), 0);
    }

    private void update() {
        Tile t = getQsTile();
        if (t == null) return;
        boolean on = Adblock.isActive(this);
        boolean pending = !on && Adblock.wantedOn(this) && starting();
        if (on) startedAt = 0;
        t.setState(on || pending ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setLabel("Adblock");
        String sub;
        if (pending) sub = "On · Starting…";
        else if (!on) sub = "Off";
        else if (Adblock.isPaused()) sub = "Paused";
        else if (Adblock.MODE_DNS.equals(Adblock.mode(this))) sub = "On · Lite";
        else {
            DnsFilterEngine e = AdblockVpnService.currentEngine();
            sub = e == null ? "Starting…" : String.format(Locale.US, "%,d blocked", e.blockedQueries.get());
        }
        t.setSubtitle(sub);
        t.updateTile();
    }
}
