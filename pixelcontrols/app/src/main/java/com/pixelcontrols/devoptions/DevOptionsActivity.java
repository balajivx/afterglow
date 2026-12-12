package com.pixelcontrols.devoptions;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;

/**
 * Launcher shortcut and long-press on the Developer options tile: switches them on if needed, opens the page, gets out
 * of the way. 2.30: translucent (a real, visible window) instead of Theme.NoDisplay, so Android 17's background
 * activity launch rules treat it as foreground when it opens Settings from a Quick Settings long-press.
 */
public class DevOptionsActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Log.i("DevOptions", "open from " + getIntent().getAction());
        DevOptions.open(this);
        finish();
        overridePendingTransition(0, 0);
    }
}
