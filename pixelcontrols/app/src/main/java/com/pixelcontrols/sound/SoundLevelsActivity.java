package com.pixelcontrols.sound;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

/**
 * Sound levels (Pixel Controls > Sound Profile > Sound levels): every volume on the phone as it is now, changed
 * right here (this screen is in front, so Android's background audio hardening doesn't apply), and the levels each
 * profile sets: Normal's ring, notifications and media, and Night's ring. Follows the volume keys while open.
 */
public class SoundLevelsActivity extends Activity {

    private static final int[] STREAMS = {AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_MUSIC,
            AudioManager.STREAM_ALARM, AudioManager.STREAM_VOICE_CALL};
    // No "Touch & system": on this Pixel it is the ring volume itself (Android aliases it), so a slider of its
    // own would only move the ring.
    private static final String[] NAMES = {"Ring", "Notifications", "Media", "Alarms", "Calls"};

    private LinearLayout root;
    private AudioManager am;
    private boolean moving; // a slider is being dragged: don't rebuild under the finger
    private int BG, CARD, CARD2, TEXT, DIM, LINE, ACCENT, WARN, WARN_SOFT;

    private final BroadcastReceiver volumes = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { if (!moving) root.post(SoundLevelsActivity.this::build); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (getActionBar() != null) getActionBar().hide();
        am = getSystemService(AudioManager.class);
        palette();
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.setBackgroundColor(BG);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(32));
        scroll.addView(root);
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        build();
        IntentFilter f = new IntentFilter("android.media.VOLUME_CHANGED_ACTION");
        f.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
        registerReceiver(volumes, f);
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { unregisterReceiver(volumes); } catch (Exception ignored) { }
    }

    private void build() {
        root.removeAllViews();
        header();
        int profile = SoundProfileManager.detectProfile(this);
        boolean silent = am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL;
        boolean linked = SoundProfileManager.notificationFollowsRing(this);

        root.addView(label("NOW · " + SoundProfileManager.getProfileName(profile).toUpperCase(java.util.Locale.ROOT)));
        LinearLayout now = card();
        if (silent) now.addView(note("Silent: the ringer is on vibrate, so Ring and Notifications are off until you pick Normal or Night."));
        if (linked) now.addView(note("On this phone notifications follow the ring volume: one slider moves both."));
        for (int k = 0; k < STREAMS.length; k++) {
            final int stream = STREAMS[k];
            boolean off = silent && (stream == AudioManager.STREAM_RING || stream == AudioManager.STREAM_NOTIFICATION);
            int min = stream == AudioManager.STREAM_VOICE_CALL || stream == AudioManager.STREAM_ALARM ? Math.max(1, minOf(stream)) : 0;
            now.addView(slider(NAMES[k], am.getStreamVolume(stream), min, am.getStreamMaxVolume(stream), !off, v -> {
                try {
                    am.setStreamVolume(stream, v, 0);
                } catch (SecurityException e) {
                    toast("Android refused: allow Do Not Disturb access for Pixel Controls");
                }
                // In Normal, what you set here is what Normal brings back later.
                if (profile == SoundProfileManager.PROFILE_NORMAL && (v > 0 || stream != AudioManager.STREAM_RING) && (stream == AudioManager.STREAM_RING
                        || stream == AudioManager.STREAM_NOTIFICATION || stream == AudioManager.STREAM_MUSIC))
                    SoundProfileManager.setNormalLevel(this, stream, v);
            }));
        }
        root.addView(now, full(16));

        root.addView(label("WHAT EACH PROFILE SETS"));
        profileCard(SoundProfileManager.PROFILE_NORMAL, profile, linked,
                "Brings these back. Changing a level above while in Normal updates them too.");
        profileCard(SoundProfileManager.PROFILE_NIGHT, profile, linked,
                "The ringer stays on, quietly. Switch a sound off to leave it as it is.");
        profileCard(SoundProfileManager.PROFILE_SILENT, profile, linked,
                "Ring and notifications are off (vibrate). Switch a sound off to leave it as it is.");
    }

    /** A profile's own card: one slider per sound type it may set. */
    private void profileCard(int which, int now, boolean linked, String what) {
        LinearLayout c = card();
        boolean active = which == now;
        c.addView(text(SoundProfileManager.getProfileName(which) + (active ? "  ·  on now" : ""), 16, active ? ACCENT : TEXT, true));
        c.addView(text(what, 13, DIM, false));
        for (int k = 0; k < STREAMS.length; k++) {
            final int stream = STREAMS[k];
            boolean ringish = stream == AudioManager.STREAM_RING || stream == AudioManager.STREAM_NOTIFICATION;
            if (which == SoundProfileManager.PROFILE_SILENT && ringish) continue;
            if (linked && stream == AudioManager.STREAM_NOTIFICATION) continue;
            // Normal's ring/notifications/media and Night's ring are always set; everything else may be left alone.
            boolean keep = !(which == SoundProfileManager.PROFILE_NORMAL && (ringish || stream == AudioManager.STREAM_MUSIC))
                    && !(which == SoundProfileManager.PROFILE_NIGHT && stream == AudioManager.STREAM_RING);
            // Far left = the lowest level Android allows: 0, except the ring (0 would mean vibrate) and alarms
            // and calls (Android's minimum is 1).
            int min = stream == AudioManager.STREAM_RING ? 1 : Math.max(0, minOf(stream));
            c.addView(profileSlider(NAMES[k], SoundProfileManager.level(this, which, stream), min,
                    am.getStreamMaxVolume(stream), keep, v -> {
                SoundProfileManager.setLevel(this, which, stream, v);
                if (active && v != SoundProfileManager.KEEP) {
                    try { am.setStreamVolume(stream, v, 0); } catch (SecurityException ignored) { }
                }
            }));
        }
        root.addView(c, full(12));
    }

    /**
     * A profile's level for one sound type. The slider runs from the lowest level Android allows (0, or 1 for
     * alarms and calls) at the far left to the maximum; where the profile may leave the volume alone, a switch
     * says whether it sets it at all ("Don't change" when off, slider greyed).
     */
    private View profileSlider(String name, int value, int min, int max, boolean keep, Change change) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(10), 0, 0);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(text(name, 15, TEXT, false), new LinearLayout.LayoutParams(0, -2, 1));
        boolean kept = value == SoundProfileManager.KEEP;
        TextView val = text(kept ? "Don't change" : level(value, max), 14, kept ? DIM : ACCENT, true);
        top.addView(val);
        SeekBar s = new SeekBar(this);
        android.widget.Switch sw = new android.widget.Switch(this);
        if (!keep) {
            // Rows without a switch keep its space, so every number in the card lines up.
            View gap = new View(this);
            top.addView(gap, new LinearLayout.LayoutParams(dp(56.5f), 1));
        }
        if (keep) {
            sw.setChecked(!kept);
            int[][] st = {{android.R.attr.state_checked}, {}};
            sw.setThumbTintList(new ColorStateList(st, new int[]{ACCENT, 0xFFFFFFFF}));
            sw.setTrackTintList(new ColorStateList(st, new int[]{ACCENT & 0x00FFFFFF | 0x66000000, DIM & 0x00FFFFFF | 0x55000000}));
            sw.setContentDescription("Set " + name);
            sw.setPadding(dp(10), 0, 0, 0);
            top.addView(sw);
        }
        box.addView(top);
        s.setMin(0);
        s.setMax(max);
        s.setProgress(kept ? min : Math.max(min, Math.min(max, value)));
        s.setEnabled(!kept);
        tint(s, !kept);
        s.setContentDescription(name + " level");
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean user) {
                if (!user) return;
                if (p < min) { b.setProgress(min); p = min; }
                val.setText(level(p, max));
                change.set(p);
            }
            @Override public void onStartTrackingTouch(SeekBar b) { moving = true; }
            @Override public void onStopTrackingTouch(SeekBar b) { moving = false; }
        });
        sw.setOnCheckedChangeListener((b, on) -> {
            s.setEnabled(on);
            tint(s, on);
            val.setText(on ? level(s.getProgress(), max) : "Don't change");
            val.setTextColor(on ? ACCENT : DIM);
            change.set(on ? s.getProgress() : SoundProfileManager.KEEP);
        });
        box.addView(s, full(0));
        return box;
    }

    private void tint(SeekBar s, boolean on) {
        s.setProgressTintList(ColorStateList.valueOf(on ? ACCENT : DIM));
        s.setThumbTintList(ColorStateList.valueOf(on ? ACCENT : DIM));
    }

    private int minOf(int stream) {
        try { return am.getStreamMinVolume(stream); } catch (Exception e) { return 0; }
    }

    private interface Change { void set(int v); }

    /** "Ring   7 / 15" and a slider that applies as it moves. */
    private View slider(String name, int value, int min, int max, boolean enabled, Change change) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(10), 0, 0);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView n = text(name, 15, enabled ? TEXT : DIM, false);
        top.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
        TextView val = text(level(value, max), 14, enabled ? ACCENT : DIM, true);
        top.addView(val);
        box.addView(top);
        SeekBar s = new SeekBar(this);
        // Every bar runs 0..max, so the same level sits at the same place on every bar; a level Android doesn't
        // allow (alarms and calls below 1) snaps back to the lowest it does.
        s.setMin(0);
        s.setMax(max);
        s.setProgress(Math.max(min, value));
        s.setEnabled(enabled);
        s.setProgressTintList(ColorStateList.valueOf(ACCENT));
        s.setThumbTintList(ColorStateList.valueOf(enabled ? ACCENT : DIM));
        s.setContentDescription(name + " volume");
        s.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int v, boolean user) {
                if (!user) return;
                if (v < min) { b.setProgress(min); v = min; }
                val.setText(level(v, max));
                change.set(v);
            }
            @Override public void onStartTrackingTouch(SeekBar b) { moving = true; }
            @Override public void onStopTrackingTouch(SeekBar b) { moving = false; root.postDelayed(SoundLevelsActivity.this::build, 300); }
        });
        box.addView(s, full(0));
        return box;
    }

    private static String level(int v, int max) {
        return v + " / " + max;
    }

    private void header() {
        LinearLayout h = new LinearLayout(this);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(0, dp(4), 0, dp(8));
        TextView back = text("‹", 34, TEXT, false);
        back.setPadding(dp(4), 0, dp(14), dp(4));
        back.setOnClickListener(v -> finish());
        back.setContentDescription("Back");
        h.addView(back);
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(text("Sound levels", 26, TEXT, true));
        t.addView(text("Every volume, and what each profile sets", 14, DIM, false));
        h.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(h);
    }

    // ---- look (same palette as the main screen)

    private void palette() {
        boolean night = com.pixelcontrols.ui.Theme.isDark(this);
        if (night) {
            BG = 0xFF0B0E13; CARD = 0xFF151A22; CARD2 = 0xFF1E2530; TEXT = 0xFFE9ECF2; DIM = 0xFF98A1B0; LINE = 0xFF232A35;
            ACCENT = 0xFF8AB4F8; WARN = 0xFFFDD663; WARN_SOFT = 0x26FDD663;
        } else {
            BG = 0xFFF3F5FA; CARD = 0xFFFFFFFF; CARD2 = 0xFFF1F3F8; TEXT = 0xFF161A22; DIM = 0xFF5E6572; LINE = 0xFFE3E7ED;
            ACCENT = 0xFF1A73E8; WARN = 0xFFA35A00; WARN_SOFT = 0x22F29900;
        }
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        if (!night) getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.15f);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private TextView note(String s) {
        TextView t = text(s, 13, WARN, false);
        t.setPadding(dp(12), dp(8), dp(12), dp(8));
        t.setBackground(round(WARN_SOFT, 12, 0));
        LinearLayout.LayoutParams lp = full(6);
        t.setLayoutParams(lp);
        return t;
    }

    private TextView label(String s) {
        TextView t = text(s, 12, ACCENT, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(4), dp(10), 0, dp(8));
        return t;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(8), dp(16), dp(14));
        c.setBackground(round(CARD, 22, LINE));
        return c;
    }

    private GradientDrawable round(int color, int r, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
        return g;
    }

    private LinearLayout.LayoutParams full(int bottom) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(bottom);
        return lp;
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void toast(String s) { android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show(); }
}
