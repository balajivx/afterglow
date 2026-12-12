package com.pixelcontrols.devoptions;

import android.graphics.drawable.Icon;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import com.pixelcontrols.R;

/**
 * Quick Settings tile (2.29): tap = Developer options on/off (off also switches USB + Wireless debugging off, like
 * Settings). Long-press = open the Developer options page (MainActivity gets QS_TILE_PREFERENCES and hands it on). Never collapses
 * the panel.
 */
public class DevOptionsTileService extends TileService {

    @Override
    public void onStartListening() {
        super.onStartListening();
        show(DevOptions.isOn(this));
    }

    private void show(boolean on) {
        Tile t = getQsTile();
        if (t == null) return;
        t.setState(on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setLabel("Developer options");
        t.setSubtitle(on ? "On" : "Off");
        t.setIcon(Icon.createWithResource(this, R.drawable.ic_dev_options));
        t.updateTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        final boolean turnOn = !DevOptions.isOn(this);
        show(turnOn);                                   // show the new state at once
        new Thread(() -> {
            boolean ok = turnOn ? DevOptions.turnOn(this) : DevOptions.turnOff(this);
            if (!ok) show(!turnOn);
        }).start();
    }
}
