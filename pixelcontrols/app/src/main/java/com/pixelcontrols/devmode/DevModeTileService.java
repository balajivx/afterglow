package com.pixelcontrols.devmode;

import android.content.Intent;
import android.provider.Settings;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

import com.pixelcontrols.bank.BankMode;
import com.pixelcontrols.bank.BankModeService;
import com.pixelcontrols.bank.PairReceiver;

/**
 * Quick Settings "Bank mode": tap before Aadhaar or a bank app (chosen apps put away, developer options, debugging and
 * accessibility off), tap again afterwards (all back). First tap ever: one-time pairing with Wireless debugging.
 * Lit = Bank mode on.
 */
public class DevModeTileService extends TileService {

    @Override
    public void onStartListening() { update(); }

    @Override
    public void onClick() {
        if (BankModeService.busy) return;
        boolean needsApps = !BankMode.chosen(this).isEmpty() || !BankMode.prefs(this).getStringSet("removed", new java.util.HashSet<>()).isEmpty();
        if (needsApps && !BankMode.paired(this)) {
            PairReceiver.start(this);
            Toast.makeText(this, "One-time setup: open Wireless debugging > Pair device with pairing code, then type the code in the notification",
                    Toast.LENGTH_LONG).show();
            com.pixelcontrols.TileLaunch.open(this, new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS), 32);
            return;
        }
        BankModeService.toggle(this);
        update();
    }

    private void update() {
        Tile t = getQsTile();
        if (t == null) return;
        boolean on = BankMode.active(this) || DevMode.active(this);
        t.setState(BankModeService.busy ? Tile.STATE_UNAVAILABLE : on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setLabel("Bank mode");
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            t.setSubtitle(BankModeService.busy ? "Working…" : on ? "On · tap when done" : BankMode.pendingRestore(this) ? "Off · apps back on Wi-Fi" : BankMode.paired(this) || BankMode.chosen(this).isEmpty() ? "Off" : "Tap to set up");
        }
        t.updateTile();
    }
}
