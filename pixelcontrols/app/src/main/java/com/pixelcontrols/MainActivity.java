package com.pixelcontrols;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.pixelcontrols.adblock.Adblock;
import com.pixelcontrols.adblock.AdblockVpnService;
import com.pixelcontrols.adblock.DnsFilterEngine;
import com.pixelcontrols.brightness.AdaptiveBrightnessManager;
import com.pixelcontrols.brightness.AutoBrightnessGuard;
import com.pixelcontrols.photo.EnhanceActivity;
import com.pixelcontrols.sound.SoundProfileManager;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {
    private static final int REQ_VPN = 1;

    private final Handler main = new Handler(Looper.getMainLooper());
    private LinearLayout root;
    private Switch adblockSwitch, videoSwitch;
    private RadioButton modeVpn, modeDns;
    private TextView adblockStatus, daemonStatus, doctor;
    private Button doctorFix;
    private Button pauseBtn;
    private TextView aaModeStatus;
    private Switch aaAutoSwitch;
    private TextView daemonIcon, daemonHeadline;
    /** Low Signal Boost: its last runs, from LowSignalLog. */
    private TextView lowSignalRuns;
    private Button daemonStartBtn, daemonStopBtn;
    private volatile Boolean daemonUp;   // null = not checked yet
    private int tick;
    private static final String MAC_START = "cd ~/Afterglow/pixel-controls && ./daemon.sh start";
    private TextView soundStatus;
    private TextView phoneBrightnessStatus;
    private Switch phoneAdaptiveSwitch;
    private SeekBar phoneBrightnessBar;
    private Button permBtn;
    private boolean updating;
    private volatile String daemonLine = "Checking helper daemon…";

    // Collapsible sections: open/closed is remembered; the header shows a live one-line summary.
    private final Map<String, TextView> summaries = new LinkedHashMap<>();
    private final Map<String, LinearLayout> sections = new LinkedHashMap<>();
    private ScrollView scroll;

    /** Section keys a notification can open (the createSection keys). */
    public static final String ADBLOCK = "Adblock", ANDROID_AUTO = "Android Auto", BATTERY_WATCH = "Battery watch",
            BANK_MODE = "Bank mode", NETWORK = "Network", SOUND = "Sound Profile";
    private static final String EXTRA_SECTION = "section";

    /** Long-press on the Developer options tile: Android sends every tile's long-press here (QS_TILE_PREFERENCES). */
    private static boolean devOptionsLongPress(Intent i) {
        if (i == null || !android.service.quicksettings.TileService.ACTION_QS_TILE_PREFERENCES.equals(i.getAction())) return false;
        android.content.ComponentName cn = i.getParcelableExtra(Intent.EXTRA_COMPONENT_NAME);
        return cn != null && cn.getClassName().endsWith(".devoptions.DevOptionsTileService");
    }

    /** A notification tap: this app, with [key]'s section open and scrolled into view. */
    public static android.app.PendingIntent openSection(android.content.Context c, String key) {
        Intent i = new Intent(c, MainActivity.class).putExtra(EXTRA_SECTION, key)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return android.app.PendingIntent.getActivity(c, 0x5EC0 + key.hashCode() % 1000, i,
                android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (devOptionsLongPress(i)) { com.pixelcontrols.devoptions.DevOptions.open(this); return; }
        setIntent(i);
        showSection(i);
    }

    private void showSection(Intent i) {
        String key = i == null ? null : i.getStringExtra(EXTRA_SECTION);
        LinearLayout section = key == null ? null : sections.get(key);
        if (section == null) return;
        i.removeExtra(EXTRA_SECTION);   // once: a rotation doesn't jump again
        LinearLayout content = (LinearLayout) section.getTag(TAG_CONTENT);
        if (content.getVisibility() != View.VISIBLE) toggleSection(key, section);
        scroll.post(() -> scroll.smoothScrollTo(0, Math.max(0, section.getTop() - dp(8))));
    }
    private static final int TAG_CHEVRON = 0x7f010000;
    private static final int TAG_CONTENT = 0x7f010001;

    // Colours: follow the phone's light / dark theme.
    private int BG, CARD, CARD2, TEXT, DIM, LINE, ACCENT, ACCENT_SOFT, ON_ACCENT, OK, BAD, WARN, OK_SOFT, BAD_SOFT, WARN_SOFT;
    private boolean dark;

    /** Each section's own icon colour (light, dark), so the list reads at a glance. */
    private int sectionColor(String key) {
        switch (key) {
            case "Adblock":          return dark ? 0xFF81C995 : 0xFF188038;
            case "DSLR":             return dark ? 0xFFC58AF9 : 0xFF8430CE;
            case "Android Auto":     return dark ? 0xFF8AB4F8 : 0xFF1A73E8;
            case "Sound Profile":    return dark ? 0xFFFCAD70 : 0xFFE8710A;
            case "Phone Brightness": return dark ? 0xFFFDD663 : 0xFFB06000;
            case "Network":          return dark ? 0xFF78D9EC : 0xFF007B83;
            case "Battery watch":    return dark ? 0xFFA8DAB5 : 0xFF137333;
            case "Bank mode":        return dark ? 0xFFF28B82 : 0xFFC5221F;
            default:                 return ACCENT;
        }
    }

    private void palette() {
        boolean night = com.pixelcontrols.ui.Theme.isDark(this);
        dark = night;
        if (night) {
            BG = 0xFF0B0E13; CARD = 0xFF151A22; CARD2 = 0xFF1E2530; TEXT = 0xFFE9ECF2; DIM = 0xFF98A1B0; LINE = 0xFF232A35;
            ACCENT = 0xFF8AB4F8; ACCENT_SOFT = 0x338AB4F8; ON_ACCENT = 0xFF0B1E3B;
            OK = 0xFF81C995; BAD = 0xFFF28B82; WARN = 0xFFFDD663; OK_SOFT = 0x2681C995; BAD_SOFT = 0x2EF28B82; WARN_SOFT = 0x26FDD663;
        } else {
            BG = 0xFFF3F5FA; CARD = 0xFFFFFFFF; CARD2 = 0xFFF1F3F8; TEXT = 0xFF161A22; DIM = 0xFF5E6572; LINE = 0xFFE6E9F0;
            ACCENT = 0xFF1A73E8; ACCENT_SOFT = 0x1F1A73E8; ON_ACCENT = 0xFFFFFFFF;
            OK = 0xFF1E8E3E; BAD = 0xFFD93025; WARN = 0xFFA35A00; OK_SOFT = 0x1A1E8E3E; BAD_SOFT = 0x1AD93025; WARN_SOFT = 0x22F29900;
        }
        if (night) getWindow().getDecorView().setSystemUiVisibility(0);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        if (!night) getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }

    private android.content.SharedPreferences ui() { return getSharedPreferences("ui", MODE_PRIVATE); }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state == null && devOptionsLongPress(getIntent())) {   // long-press on the Developer options tile
            com.pixelcontrols.devoptions.DevOptions.open(this);
            finish();
            return;
        }
        Cleanup.removedFastCharge(this);
        if (getActionBar() != null) getActionBar().hide();   // the page has its own header
        com.pixelcontrols.ui.Theme.apply(this);
        palette();
        scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(20), dp(16), dp(32));
        scroll.setBackgroundColor(BG);
        scroll.addView(root);
        setContentView(scroll);

        header();

        // Network doctor: always shows the internet / Private DNS state under the title; "Fix now" when broken
        doctor = body("");
        doctor.setPadding(dp(14), dp(10), dp(14), dp(10));
        root.addView(doctor, fullWidth());
        doctorFix = button("Fix now: set Private DNS to Automatic", click(new Runnable() { public void run() { fixDns(); } }));
        primary(doctorFix);
        doctorFix.setVisibility(View.GONE);
        root.addView(doctorFix, fullWidth());

        // All sections
        buildAdblockSection();
        buildDslrSection();
        buildAndroidAutoSection();
        buildSoundProfileSection();
        buildPhoneBrightnessSection();
        buildNetworkSection();
        buildBatteryWatchSection();
        buildBankModeSection();
        com.pixelcontrols.battery.BatteryWatch.schedule(this);

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
        }

        com.pixelcontrols.brightness.AutoBrightnessGuard.schedule(this);
        if (SecureSettings.strictByUs(this) || SecureSettings.liteFellBack(this)) com.pixelcontrols.adblock.LiteDnsWatch.register(this);
        showSection(getIntent());
    }

    private TextView heroGreeting, chipSound, chipBattery, chipTheme;

    /**
     * The hero card: a blue-violet gradient with the app's name, a greeting with the date, three live chips (sound
     * profile, battery, and the theme pill that switches Auto / Light / Dark), and the version.
     */
    private void header() {
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                dark ? new int[]{0xFF1C3D8F, 0xFF3B2A8C, 0xFF5B2580} : new int[]{0xFF1A73E8, 0xFF5B5CF0, 0xFF8E44EC});
        g.setCornerRadius(dp(28));
        hero.setBackground(g);
        hero.setElevation(dp(dark ? 0 : 3));
        hero.setPadding(dp(20), dp(18), dp(20), dp(18));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("Pixel Controls");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 27);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setTextColor(0xFFFFFFFF);
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String vn = "";
        try { vn = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) { }
        top.addView(glassChip("v" + vn, 12));
        hero.addView(top);

        heroGreeting = new TextView(this);
        heroGreeting.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        heroGreeting.setTextColor(0xD9FFFFFF);
        heroGreeting.setPadding(0, dp(2), 0, dp(14));
        hero.addView(heroGreeting);

        LinearLayout chips = new LinearLayout(this);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        chipSound = glassChip("", 13);
        chipSound.setOnClickListener(v -> showSection(new Intent().putExtra(EXTRA_SECTION, "Sound Profile")));
        chipBattery = glassChip("", 13);
        chipBattery.setOnClickListener(v -> showSection(new Intent().putExtra(EXTRA_SECTION, "Battery watch")));
        chipTheme = glassChip("", 13);
        chipTheme.setContentDescription("App theme");
        chipTheme.setOnClickListener(v -> {
            int next = (com.pixelcontrols.ui.Theme.mode(this) + 1) % 3;
            com.pixelcontrols.ui.Theme.set(this, next);
            Toast.makeText(this, "Theme: " + com.pixelcontrols.ui.Theme.name(next)
                    + (next == 0 ? " (follows the phone)" : ""), Toast.LENGTH_SHORT).show();
            recreate();
        });
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cp.setMarginEnd(dp(8));
        chips.addView(chipSound, cp);
        chips.addView(chipBattery, new LinearLayout.LayoutParams(cp));
        View fill = new View(this);
        chips.addView(fill, new LinearLayout.LayoutParams(0, 1, 1f));
        chips.addView(chipTheme);
        hero.addView(chips);

        LinearLayout.LayoutParams lp = fullWidth();
        lp.bottomMargin = dp(14);
        lp.topMargin = dp(4);
        root.addView(hero, lp);
        refreshHero();
    }

    /** A frosted pill on the gradient. */
    private TextView glassChip(String text, int sp) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(0xFFFFFFFF);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(dp(12), dp(6), dp(12), dp(6));
        t.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33FFFFFF),
                round(0x2EFFFFFF, 16, 0x40FFFFFF), null));
        return t;
    }

    private void refreshHero() {
        if (heroGreeting == null) return;
        java.util.Calendar c = java.util.Calendar.getInstance();
        int h = c.get(java.util.Calendar.HOUR_OF_DAY);
        String hello = h < 5 ? "Good night" : h < 12 ? "Good morning" : h < 17 ? "Good afternoon" : h < 22 ? "Good evening" : "Good night";
        heroGreeting.setText(hello + "  ·  " + new java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.getDefault()).format(c.getTime()));
        int p = SoundProfileManager.getActiveProfile(this);
        chipSound.setText((p == SoundProfileManager.PROFILE_SILENT ? "🔕 " : p == SoundProfileManager.PROFILE_NIGHT ? "🌙 " : "🔔 ")
                + (p == SoundProfileManager.PROFILE_NIGHT ? "Night" : SoundProfileManager.getProfileName(p)));
        android.os.BatteryManager bm = getSystemService(android.os.BatteryManager.class);
        int pct = bm == null ? -1 : bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY);
        boolean charging = bm != null && bm.isCharging();
        chipBattery.setText((charging ? "⚡ " : "🔋 ") + (pct >= 0 ? pct + "%" : "—"));
        int m = com.pixelcontrols.ui.Theme.mode(this);
        chipTheme.setText((m == com.pixelcontrols.ui.Theme.DARK ? "☾  " : m == com.pixelcontrols.ui.Theme.LIGHT ? "☀  " : "◐  ")
                + com.pixelcontrols.ui.Theme.name(m));
    }

    private LinearLayout createSection(String title, String key) { return createSection(title, key, 0); }

    /** A rounded card: icon, title, a live one-line summary, chevron. Tap the header to open or close it (remembered). */
    private LinearLayout createSection(String title, String key, int icon) {
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setBackground(round(CARD, 24, dark ? LINE : 0));
        if (!dark) { section.setElevation(getResources().getDisplayMetrics().density * 1.5f); section.setOutlineSpotShadowColor(0x33223355); }
        section.setPadding(dp(16), dp(14), dp(16), dp(14));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setOnClickListener(v -> toggleSection(key, section));
        header.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(ACCENT_SOFT), null, round(0xFFFFFFFF, 14, 0)));

        if (icon != 0) {
            ImageView ic = new ImageView(this);
            ic.setImageResource(icon);
            int tint = sectionColor(key);
            ic.setColorFilter(tint);
            ic.setBackground(round(tint & 0x00FFFFFF | (dark ? 0x2E000000 : 0x1F000000), 14, 0));
            ic.setPadding(dp(9), dp(9), dp(9), dp(9));
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(dp(42), dp(42));
            ip.setMarginEnd(dp(14));
            header.addView(ic, ip);
        }

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titleView.setTextColor(TEXT);
        texts.addView(titleView);
        TextView summary = new TextView(this);
        summary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        summary.setTextColor(DIM);
        summary.setSingleLine(true);
        summary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        summary.setVisibility(View.GONE);
        texts.addView(summary);
        summaries.put(key, summary);
        header.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView chevron = new ImageView(this);
        chevron.setImageResource(R.drawable.ic_chevron);
        chevron.setColorFilter(DIM);
        header.addView(chevron, new LinearLayout.LayoutParams(dp(24), dp(24)));
        section.setTag(TAG_CHEVRON, chevron);
        section.addView(header, fullWidth());

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setId(View.generateViewId());
        content.setPadding(0, dp(10), 0, dp(2));
        section.setTag(TAG_CONTENT, content);
        section.addView(content, fullWidth());

        boolean open = ui().getBoolean("open_" + key, false);
        content.setVisibility(open ? View.VISIBLE : View.GONE);
        chevron.setRotation(open ? 180 : 0);

        root.addView(section, fullWidthWithMargin());
        sections.put(key, section);
        return content;
    }

    private void toggleSection(String key, LinearLayout section) {
        LinearLayout content = (LinearLayout) section.getTag(TAG_CONTENT);
        ImageView chevron = (ImageView) section.getTag(TAG_CHEVRON);
        boolean open = content.getVisibility() != View.VISIBLE;
        ui().edit().putBoolean("open_" + key, open).apply();
        content.setVisibility(open ? View.VISIBLE : View.GONE);
        chevron.animate().rotation(open ? 180 : 0).setDuration(150).start();
    }

    /** The section's one-line summary under its title; accent-coloured when the feature is on. */
    private void summary(String key, String text, boolean on) {
        TextView t = summaries.get(key);
        if (t == null) return;
        t.setText(text);
        t.setTextColor(on ? ACCENT : DIM);
        t.setVisibility(text == null || text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** "How it works": the long explanation, folded away until tapped. */
    /** The newest runs first (5 at most), with a one-line verdict on top. */
    private void showLowSignalRuns() {
        java.util.List<org.json.JSONObject> runs = LowSignalLog.runs(this);
        if (runs.isEmpty()) {
            lowSignalRuns.setText("No runs yet. Turn Low Signal on where the signal is weak; each run is noted here.");
            return;
        }
        StringBuilder sb = new StringBuilder();
        String v = LowSignalLog.verdict(runs);
        if (!v.isEmpty()) sb.append(v).append("\n\n");
        for (int i = runs.size() - 1, n = 0; i >= 0 && n < 5; i--, n++) {
            if (n > 0) sb.append("\n\n");
            sb.append(LowSignalLog.describe(this, runs.get(i)));
        }
        lowSignalRuns.setText(sb.toString());
    }

    private void help(LinearLayout parent, String text) {
        final TextView body = bodySmall(text);
        body.setVisibility(View.GONE);
        body.setPadding(dp(12), dp(10), dp(12), dp(10));
        body.setBackground(round(CARD2, 14, 0));
        final TextView link = new TextView(this);
        link.setText("How it works  ›");
        link.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        link.setTextColor(ACCENT);
        link.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        link.setPadding(dp(2), dp(10), dp(2), dp(6));
        link.setOnClickListener(v -> {
            boolean show = body.getVisibility() != View.VISIBLE;
            body.setVisibility(show ? View.VISIBLE : View.GONE);
            link.setText(show ? "How it works  ⌃" : "How it works  ›");
        });
        parent.addView(link, fullWidth());
        parent.addView(body, fullWidth());
    }

    private android.graphics.drawable.GradientDrawable round(int color, int radiusDp, int stroke) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
        return g;
    }

    /** Tonal pill (default) or filled pill (primary), with a touch ripple; disabled ones fade. */
    private void stylePill(Button b, boolean filled) {
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setTextColor(new android.content.res.ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{DIM, filled ? ON_ACCENT : ACCENT}));
        b.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(filled ? 0x40FFFFFF : ACCENT_SOFT), round(filled ? ACCENT : ACCENT_SOFT, 20, 0), null));
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        b.setPadding(dp(14), dp(6), dp(14), dp(6));
    }

    private Button primary(Button b) { stylePill(b, true); return b; }

    private void styleSwitch(Switch sw) {
        sw.setTextColor(TEXT);
        sw.setThumbTintList(new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{ACCENT, 0xFFFFFFFF}));
        sw.setTrackTintList(new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{ACCENT_SOFT, LINE}));
        sw.setPadding(0, dp(6), 0, dp(6));
    }

    private void buildAdblockSection() {
        LinearLayout content = createSection("Adblock", "Adblock", R.drawable.ic_shield);

        // Main toggle
        adblockSwitch = new Switch(this);
        adblockSwitch.setText("Block ads, pop-ups & trackers");
        adblockSwitch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        adblockSwitch.setTextColor(TEXT);
        adblockSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean on) { if (!updating) setAdblock(on); }
        });
        styleSwitch(adblockSwitch);
        content.addView(adblockSwitch, fullWidth());
        adblockStatus = bodySmall("");
        content.addView(adblockStatus, fullWidth());

        // Mode selection
        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        modeRow.setGravity(Gravity.CENTER_VERTICAL);

        modeVpn = new RadioButton(this);
        modeVpn.setId(View.generateViewId());
        modeVpn.setText("Full filter");
        modeVpn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);

        modeDns = new RadioButton(this);
        modeDns.setId(View.generateViewId());
        modeDns.setText("Lite (DNS)");
        modeDns.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        for (RadioButton rb : new RadioButton[]{modeVpn, modeDns}) {
            rb.setTextColor(TEXT);
            rb.setButtonTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        }

        RadioGroup modes = new RadioGroup(this);
        modes.setOrientation(LinearLayout.HORIZONTAL);
        modes.addView(modeVpn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        modes.addView(modeDns, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        modes.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(RadioGroup g, int id) {
                if (updating) return;
                Intent consent = Adblock.setMode(MainActivity.this, id == modeDns.getId() ? Adblock.MODE_DNS : Adblock.MODE_VPN);
                if (consent != null) startActivityForResult(consent, REQ_VPN);
                refresh();
            }
        });

        TextView modeLabel = new TextView(this);
        modeLabel.setText("Mode:");
        modeLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        modeLabel.setTextColor(DIM);
        modeLabel.setPadding(0, 0, dp(12), 0);

        modeRow.addView(modeLabel);
        modeRow.addView(modes, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        content.addView(modeRow, fullWidth());

        // Mode descriptions
        TextView modeDesc = new TextView(this);
        modeDesc.setText("Full: filter on the phone with per-app bypass, OTT packs and a live log (VPN icon)\nLite: Private DNS → AdGuard DNS (no VPN icon, no per-app control)");
        modeDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        modeDesc.setTextColor(DIM);
        modeDesc.setPadding(0, dp(4), 0, dp(8));
        content.addView(modeDesc, fullWidth());

        // Video blocking
        videoSwitch = new Switch(this);
        videoSwitch.setText("Maximum OTT ad blocking");
        videoSwitch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        videoSwitch.setTextColor(TEXT);
        videoSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean on) { if (!updating) Adblock.setVideoCompat(MainActivity.this, !on); }
        });
        styleSwitch(videoSwitch);
        content.addView(videoSwitch, fullWidth());

        // Action buttons row
        LinearLayout actions1 = buttonRow();
        rowButton(actions1, "OTT packs", click(new Runnable() { public void run() { showPacks(); } }));
        pauseBtn = rowButton(actions1, "Pause 10 min", new View.OnClickListener() {
            @Override public void onClick(View v) {
                AdblockVpnService s = instanceOrNull();
                if (s == null) return;
                if (s.isPaused()) s.resumeNow(); else s.pause();
                Toast.makeText(MainActivity.this, s.isPaused() ? "Paused 10 min" : "Resumed", Toast.LENGTH_SHORT).show();
                refresh();
            }
        });
        content.addView(actions1, fullWidth());

        LinearLayout actions2 = buttonRow();
        rowButton(actions2, "Blocked", click(new Runnable() { public void run() { showRecent(); } }));
        rowButton(actions2, "Lookups", click(new Runnable() { public void run() { showLookups(); } }));
        content.addView(actions2, fullWidth());

        LinearLayout actions3 = buttonRow();
        rowButton(actions3, "My blocks", click(new Runnable() { public void run() { showUserBlocklist(); } }));
        rowButton(actions3, "Bypass apps", click(new Runnable() { public void run() {
            startActivity(new Intent(MainActivity.this, com.pixelcontrols.adblock.BypassAppsActivity.class)); } }));
        content.addView(actions3, fullWidth());

        LinearLayout actions4 = buttonRow();
        rowButton(actions4, "Allowlist", click(new Runnable() { public void run() { showAllowlist(); } }));
        rowButton(actions4, "Update list", click(new Runnable() { public void run() { updateList(); } }));
        content.addView(actions4, fullWidth());

        TextView tip = bodySmall("Tip: Add 'Adblock' tile to Quick Settings. Long-press app icon for 'Toggle Adblock' shortcut.");
        content.addView(tip, fullWidth());
    }

    private void buildDslrSection() {
        LinearLayout content = createSection("DSLR", "DSLR", R.drawable.ic_enhance);

        TextView desc = body("Just took a photo? Swipe down and tap the DSLR tile — it edits your latest photo and saves the copy. "
                + "For any other photo: in your gallery use Share → DSLR, Edit in → DSLR, or Open with → DSLR. "
                + "Each photo gets its own settings. You get a copy with correct exposure, white balance, and detail; the original is never changed.");
        content.addView(desc, fullWidth());

        button(content, "Edit a photo…", click(new Runnable() { public void run() { startActivity(new Intent(MainActivity.this, EnhanceActivity.class)); } }));
    }

    private void buildAndroidAutoSection() {
        LinearLayout content = createSection("Android Auto", "Android Auto", R.drawable.ic_car);

        // Wired/Wireless Mode (no helper daemon: the app switches Wi-Fi itself, see auto/Car)
        TextView modeTitle = new TextView(this);
        modeTitle.setText("Wired ↔ Wireless");
        modeTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        modeTitle.setTypeface(Typeface.DEFAULT_BOLD);
        modeTitle.setTextColor(TEXT);
        modeTitle.setPadding(0, 0, 0, dp(8));
        content.addView(modeTitle, fullWidth());

        aaModeStatus = bodySmall("");
        content.addView(aaModeStatus, fullWidth());

        aaAutoSwitch = new Switch(this);
        aaAutoSwitch.setText("Switch to wired automatically when I plug in the cable in the car");
        aaAutoSwitch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        aaAutoSwitch.setTextColor(TEXT);
        aaAutoSwitch.setChecked(com.pixelcontrols.auto.Car.auto(this));
        aaAutoSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean on) {
                com.pixelcontrols.auto.Car.prefs(MainActivity.this).edit().putBoolean("auto", on).apply();
            }
        });
        styleSwitch(aaAutoSwitch);
        content.addView(aaAutoSwitch, fullWidth());

        LinearLayout modeRow1 = buttonRow();
        rowButton(modeRow1, "Wired now", click(new Runnable() { public void run() {
            com.pixelcontrols.auto.Car.log(MainActivity.this, "app: Wired now · " + com.pixelcontrols.auto.Car.state(MainActivity.this));
            if (!com.pixelcontrols.auto.Car.plugged(MainActivity.this))
                Toast.makeText(MainActivity.this, "Plug the cable into the car's Android Auto port first", Toast.LENGTH_SHORT).show();
            else if (com.pixelcontrols.auto.Car.port(MainActivity.this) == com.pixelcontrols.auto.Car.Port.CHARGING)
                askChargingPort();
            else if (!com.pixelcontrols.auto.Car.wifiOn(MainActivity.this))
                Toast.makeText(MainActivity.this, "Wi-Fi is already off: unplug and plug the cable back in for wired", Toast.LENGTH_LONG).show();
            else if (com.pixelcontrols.auto.Car.goWired(MainActivity.this))
                Toast.makeText(MainActivity.this, "Wi-Fi off: wired Android Auto starts over the cable", Toast.LENGTH_SHORT).show();
            else
                Toast.makeText(MainActivity.this, "Android didn't let Pixel Controls turn Wi-Fi off", Toast.LENGTH_LONG).show();
            updateAaModeUi();
        } }));
        rowButton(modeRow1, "Wireless now", click(new Runnable() { public void run() {
            com.pixelcontrols.auto.Car.goWireless(MainActivity.this, true);
            updateAaModeUi();
        } }));
        content.addView(modeRow1, fullWidth());
        LinearLayout carRow = buttonRow();
        rowButton(carRow, "Car ports", click(new Runnable() { public void run() {
            startActivity(new Intent(MainActivity.this, com.pixelcontrols.auto.CarPortsActivity.class));
        } }));
        // The car event log is for troubleshooting only: behind a button, not on the screen.
        rowButton(carRow, "Car log", click(new Runnable() { public void run() { showCarLog(); } }));
        content.addView(carRow, fullWidth());

        help(content, "Pixel Controls learns each car by itself: a car seen running wireless Android Auto gets Wi-Fi switched "
                + "off when you plug in; a car that starts wired on its own (wired-only cars) is left alone. "
                + "When the phone connects to the car's Bluetooth, Pixel Controls waits for the cable. Once the car "
                + "takes Android Auto over USB, Wi-Fi goes off (wireless Android Auto needs it), so the car uses the cable. "
                + "Unplug or leave the car and Wi-Fi comes back (a re-plug within 15 s stays wired). The car's charging port is left "
                + "alone: a port without a data link is never switched, and the first time you use a new data port you're asked once "
                + "(per car). Car ports lists every saved port by car: switch one between Android Auto and charging only, rename it "
                + "(Console, Armrest…) or forget it, e.g. after a wrong tap. Your own choice always wins over automatic detection. "
                + "No helper daemon needed; works after a restart. Also via the 'Android Auto' Quick Settings tile (lit = wired).");
    }

    private void buildSoundProfileSection() {
        LinearLayout content = createSection("Sound Profile", "Sound Profile", R.drawable.ic_sound_normal);

        soundStatus = bodySmall("");
        content.addView(soundStatus, fullWidth());

        // Permission warning
        if (!SoundProfileManager.hasNotificationPolicyAccess(this)) {
            LinearLayout permRow = new LinearLayout(this);
            permRow.setOrientation(LinearLayout.HORIZONTAL);
            permRow.setGravity(Gravity.CENTER_VERTICAL);
            permRow.setBackground(round(WARN_SOFT, 14, 0));
            permRow.setPadding(dp(12), dp(8), dp(12), dp(8));

            TextView warn = new TextView(this);
            warn.setText("⚠ Allow Do Not Disturb access to change sound profiles");
            warn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            warn.setTextColor(WARN);
            permRow.addView(warn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            Button grant = new Button(this);
            grant.setText("Grant");
            grant.setAllCaps(false);
            grant.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            stylePill(grant, true);
        grant.setOnClickListener(v -> SoundProfileManager.requestNotificationPolicyAccess(this));
            permRow.addView(grant);

            content.addView(permRow, fullWidth());
        }

        LinearLayout soundRow = buttonRow();
        soundButtons[0] = rowButton(soundRow, "Normal", click(new Runnable() {
            public void run() {
                if (!SoundProfileManager.hasNotificationPolicyAccess(MainActivity.this)) {
                    Toast.makeText(MainActivity.this, "Allow Do Not Disturb access first", Toast.LENGTH_SHORT).show();
                    SoundProfileManager.requestNotificationPolicyAccess(MainActivity.this);
                    return;
                }
                soundProfile(SoundProfileManager.PROFILE_NORMAL);
                updateSoundUi();
            }
        }));
        soundButtons[1] = rowButton(soundRow, "Silent", click(new Runnable() {
            public void run() {
                if (!SoundProfileManager.hasNotificationPolicyAccess(MainActivity.this)) {
                    Toast.makeText(MainActivity.this, "Allow Do Not Disturb access first", Toast.LENGTH_SHORT).show();
                    SoundProfileManager.requestNotificationPolicyAccess(MainActivity.this);
                    return;
                }
                soundProfile(SoundProfileManager.PROFILE_SILENT);
                updateSoundUi();
            }
        }));
        soundButtons[2] = rowButton(soundRow, "Night", click(new Runnable() {
            public void run() {
                if (!SoundProfileManager.hasNotificationPolicyAccess(MainActivity.this)) {
                    Toast.makeText(MainActivity.this, "Allow Do Not Disturb access first", Toast.LENGTH_SHORT).show();
                    SoundProfileManager.requestNotificationPolicyAccess(MainActivity.this);
                    return;
                }
                soundProfile(SoundProfileManager.PROFILE_NIGHT);
                updateSoundUi();
            }
        }));
        content.addView(soundRow, fullWidth());

        content.addView(bodySmall("Normal brings back your volumes; Silent (vibrate) and Night (quiet ring) set the levels you choose in Sound levels. Also via the 'Sound Profile' Quick Settings tile."), fullWidth());
        button(content, "Sound levels…", click(new Runnable() { public void run() {
            startActivity(new Intent(MainActivity.this, com.pixelcontrols.sound.SoundLevelsActivity.class)); } }));
    }

    private void buildPhoneBrightnessSection() {
        LinearLayout content = createSection("Phone Brightness", "Phone Brightness", R.drawable.ic_brightness_auto);

        permBtn = button(content, "Grant Modify System Settings Permission", click(new Runnable() {
            public void run() {
                Intent intent = new Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS);
                intent.setData(android.net.Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            }
        }));
        permBtn.setVisibility(AdaptiveBrightnessManager.canWriteSettings(this) ? View.GONE : View.VISIBLE);

        phoneBrightnessStatus = bodySmall("");
        content.addView(phoneBrightnessStatus, fullWidth());

        phoneAdaptiveSwitch = new Switch(this);
        phoneAdaptiveSwitch.setText("Adaptive Brightness (Auto)");
        phoneAdaptiveSwitch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        phoneAdaptiveSwitch.setTextColor(TEXT);
        phoneAdaptiveSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean on) {
                if (!updating && on != AdaptiveBrightnessManager.isAdaptive(MainActivity.this)) {
                    if (on) AdaptiveBrightnessManager.setAdaptiveAtLevel(MainActivity.this);
                    else AdaptiveBrightnessManager.restoreManualPreset(MainActivity.this);
                    updatePhoneBrightnessUi();
                }
            }
        });
        styleSwitch(phoneAdaptiveSwitch);
        content.addView(phoneAdaptiveSwitch, fullWidth());

        phoneBrightnessBar = new SeekBar(this);
        phoneBrightnessBar.setMax(100);
        phoneBrightnessBar.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        phoneBrightnessBar.setThumbTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        phoneBrightnessBar.setProgress(AdaptiveBrightnessManager.getCurrentBrightnessPercent(this));
        phoneBrightnessBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                if (AdaptiveBrightnessManager.isAdaptive(MainActivity.this)) {
                    // Auto: this bar is the user's Auto level (the only place it can change)
                    AutoBrightnessGuard.previewLevel(MainActivity.this, (progress - 50) / 50f);
                } else {
                    AdaptiveBrightnessManager.setBrightnessPercent(MainActivity.this, progress);
                }
                updatePhoneBrightnessUi();
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                if (AdaptiveBrightnessManager.isAdaptive(MainActivity.this))
                    AutoBrightnessGuard.setLevel(MainActivity.this, (seekBar.getProgress() - 50) / 50f);
            }
        });
        content.addView(phoneBrightnessBar, fullWidth());

        LinearLayout brRow = buttonRow();
        rowButton(brRow, "Save as M Preset", click(new Runnable() {
            public void run() {
                int pct = phoneBrightnessBar.getProgress();
                AdaptiveBrightnessManager.saveManualPreset(MainActivity.this, pct);
                Toast.makeText(MainActivity.this, "Saved " + pct + "% as M preset", Toast.LENGTH_SHORT).show();
                updatePhoneBrightnessUi();
            }
        }));
        rowButton(brRow, "Restore M Preset", click(new Runnable() {
            public void run() {
                AdaptiveBrightnessManager.restoreManualPreset(MainActivity.this);
                updatePhoneBrightnessUi();
            }
        }));
        content.addView(brRow, fullWidth());

        content.addView(bodySmall("Auto: the bar sets your Auto level (middle = standard); moving the phone's own slider in Auto is never learned. Manual: the bar sets the brightness. The 'Brightness Mode' tile toggles between Auto (your level) and the saved 'M' preset."), fullWidth());
    }

    private void buildNetworkSection() {
        LinearLayout content = createSection("Low Signal Boost", "Network", R.drawable.ic_signal_low);

        // Low signal (the app does all of this itself)
        LinearLayout row1 = buttonRow();
        rowButton(row1, "Low Signal ON", click(new Runnable() { public void run() { daemon("ON", true); } }));
        rowButton(row1, "Low Signal OFF", click(new Runnable() { public void run() { daemon("OFF", true); } }));
        content.addView(row1, fullWidth());

        help(content, "Low Signal: the app you have open gets the weak connection. Background apps can't start new "
                + "downloads (on battery and on the charger), Battery & Data Saver on battery, mobile data kept ready, quicker Wi-Fi "
                + "handover, Private DNS → Automatic, DNS accelerator. OFF restores every setting exactly.");

        LinearLayout rowApps = buttonRow();
        rowButton(rowApps, "Apps left alone (payments, banks)", click(new Runnable() { public void run() {
            startActivity(new Intent(MainActivity.this, com.pixelcontrols.adblock.BypassAppsActivity.class)); } }));
        content.addView(rowApps, fullWidth());

        // Its own record: before / 20 s after / at off, so "did it help?" has an answer.
        TextView runsTitle = new TextView(this);
        runsTitle.setText("Last runs");
        runsTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        runsTitle.setTypeface(Typeface.DEFAULT_BOLD);
        runsTitle.setTextColor(TEXT);
        runsTitle.setPadding(0, dp(12), 0, dp(4));
        content.addView(runsTitle, fullWidth());
        lowSignalRuns = bodySmall("");
        lowSignalRuns.setPadding(dp(12), dp(10), dp(12), dp(10));
        lowSignalRuns.setBackground(round(CARD2, 14, 0));
        content.addView(lowSignalRuns, fullWidth());
        help(content, "Each time Low Signal turns on, the app notes the network, the signal and the app on screen, and "
                + "times a tiny test request (Google's connection check). It does that just before switching anything, "
                + "20 s later, and when you turn it off: before → during → at off. Lower is faster; \"failed\" means no "
                + "reply within 3 s. The 4G lock is skipped when 5G is strong (good or great), since leaving a strong 5G "
                + "only slows things down. The last 7 days are kept on the phone.");

        // Optional helper (shell-only extras)
        TextView helperTitle = new TextView(this);
        helperTitle.setText("Optional helper (from the Mac)");
        helperTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        helperTitle.setTypeface(Typeface.DEFAULT_BOLD);
        helperTitle.setTextColor(TEXT);
        helperTitle.setPadding(0, dp(12), 0, dp(4));
        content.addView(helperTitle, fullWidth());

        // Daemon status card
        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusRow.setBackground(round(CARD2, 14, 0));
        statusRow.setPadding(dp(12), dp(10), dp(12), dp(10));
        daemonIcon = new TextView(this);
        daemonIcon.setText("⚪");
        daemonIcon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        daemonIcon.setPadding(0, 0, dp(10), 0);
        statusRow.addView(daemonIcon);
        daemonHeadline = new TextView(this);
        daemonHeadline.setText("Helper daemon: checking…");
        daemonHeadline.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        daemonHeadline.setTypeface(Typeface.DEFAULT_BOLD);
        daemonHeadline.setTextColor(TEXT);
        statusRow.addView(daemonHeadline, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        content.addView(statusRow, fullWidth());

        daemonStatus = bodySmall("");
        content.addView(daemonStatus, fullWidth());

        LinearLayout daemonBtnRow = buttonRow();
        daemonStartBtn = new Button(this);
        daemonStartBtn.setText("▶ Start…");
        daemonStartBtn.setAllCaps(false);
        daemonStartBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        stylePill(daemonStartBtn, false);
        daemonStartBtn.setOnClickListener(v -> showStartOptions());
        daemonBtnRow.addView(daemonStartBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        daemonStopBtn = new Button(this);
        daemonStopBtn.setText("■ Stop");
        daemonStopBtn.setAllCaps(false);
        daemonStopBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        daemonStopBtn.setOnClickListener(v -> confirmStopDaemon());
        stylePill(daemonStopBtn, false);
        LinearLayout.LayoutParams stopLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        stopLp.setMarginStart(dp(8));
        daemonBtnRow.addView(daemonStopBtn, stopLp);
        content.addView(daemonBtnRow, fullWidth());

        help(content, "Adds two Low Signal extras Android only allows from a computer: the 4G lock (no hunting for "
                + "weak 5G) and Data Saver while charging. Not needed for anything else. Start it from your Mac over USB; it keeps "
                + "running after you unplug, until the phone restarts. Stop undoes its extras and ends it.");

        // Command + copy (manual fallback)
        LinearLayout cmdRow = new LinearLayout(this);
        cmdRow.setOrientation(LinearLayout.HORIZONTAL);
        cmdRow.setGravity(Gravity.CENTER_VERTICAL);
        cmdRow.setBackground(round(0xFF263238, 12, 0));
        cmdRow.setPadding(dp(12), dp(8), dp(8), dp(8));
        TextView cmdText = new TextView(this);
        cmdText.setText(MAC_START);
        cmdText.setTextColor(0xFF8BC34A);
        cmdText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        cmdText.setTypeface(Typeface.MONOSPACE);
        cmdText.setTextIsSelectable(true);
        cmdRow.addView(cmdText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button copyBtn = new Button(this);
        copyBtn.setText("Copy");
        copyBtn.setAllCaps(false);
        copyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        stylePill(copyBtn, false);
        copyBtn.setOnClickListener(v -> copyToClipboard(MAC_START, "Mac command copied"));
        cmdRow.addView(copyBtn);
        content.addView(cmdRow, fullWidth());

    }

    private TextView batteryWatchStatus;

    private void buildBatteryWatchSection() {
        LinearLayout content = createSection("Battery watch", "Battery watch", R.drawable.ic_battery);
        final Switch on = new Switch(this);
        on.setText("Tell me when an app is busy in the background");
        on.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        on.setTextColor(TEXT);
        on.setChecked(com.pixelcontrols.battery.BatteryWatch.enabled(this));
        styleSwitch(on);
        on.setOnCheckedChangeListener((b, v) -> com.pixelcontrols.battery.BatteryWatch.setEnabled(MainActivity.this, v));
        content.addView(on, fullWidth());
        batteryWatchStatus = bodySmall("");
        content.addView(batteryWatchStatus, fullWidth());
        LinearLayout row = buttonRow();
        rowButton(row, "Check now", click(new Runnable() { public void run() { batteryWatchNow(); } }));
        rowButton(row, "Exempt apps", click(new Runnable() { public void run() { showExemptApps(); } }));
        content.addView(row, fullWidth());
        help(content, "About once an hour on battery, Pixel Controls looks at the last 2 hours. An app that ran 30 min "
                + "or more in the background (not on screen), or used 50 MB or more of data there, gets a notification: open its "
                + "page to Force stop it or set Battery → Restricted, or tap It's fine to exempt it. Exempt apps (e.g. work apps) "
                + "are never tracked; choose them under Exempt apps. At most 3 a day. "
                + "Android doesn't let apps read other apps' exact battery use, so running time and data stand in for it.");
        updateBatteryWatchUi();
    }

    private void updateBatteryWatchUi() {
        if (batteryWatchStatus == null) return;
        android.content.SharedPreferences p = getSharedPreferences("battery_watch", MODE_PRIVATE);
        long at = p.getLong("lastAt", 0);
        String last = p.getString("last", "");
        batteryWatchStatus.setText(at == 0 ? "No check yet." : "Busiest in the background (checked "
                + DateUtils.getRelativeTimeSpanString(at) + "):\n" + (last.isEmpty() ? "nothing worth mentioning" : last));
    }

    /** Measure now and show it (no notifications: those come from the hourly check). */
    private void batteryWatchNow() {
        new Thread(() -> {
            java.util.Map<String, com.pixelcontrols.battery.BatteryWatch.Usage> m = com.pixelcontrols.battery.BatteryWatch.measure(this);
            List<com.pixelcontrols.battery.BatteryWatch.Usage> top = new ArrayList<>(m.values());
            top.sort((a, b) -> a.bgRunMs != b.bgRunMs ? Long.compare(b.bgRunMs, a.bgRunMs) : Long.compare(b.bgBytes, a.bgBytes));
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < Math.min(5, top.size()); i++) {
                com.pixelcontrols.battery.BatteryWatch.Usage u = top.get(i);
                if (u.bgRunMs < 60_000 && u.bgBytes < 1_000_000) break;
                b.append(com.pixelcontrols.battery.BatteryWatch.labelOf(this, u.pkg)).append(": ")
                        .append(com.pixelcontrols.battery.BatteryWatch.describeUsage(u)).append('\n');
            }
            getSharedPreferences("battery_watch", MODE_PRIVATE).edit().putString("last", b.toString().trim())
                    .putLong("lastAt", System.currentTimeMillis()).apply();
            main.post(this::updateBatteryWatchUi);
        }).start();
    }

    private TextView bankStatus;
    private Button bankToggle, bankSetup;

    /** Bank mode: what the tile does, its one-time setup, and which apps it puts away. */
    private void buildBankModeSection() {
        LinearLayout content = createSection("Bank mode", "Bank mode", R.drawable.ic_police);
        bankStatus = body("");
        bankStatus.setPadding(dp(12), dp(10), dp(12), dp(10));
        bankStatus.setBackground(round(CARD2, 14, 0));
        content.addView(bankStatus, fullWidth());
        bankToggle = primary(button("Turn on", click(new Runnable() { public void run() {
            if (com.pixelcontrols.bank.BankModeService.busy) return;
            if (!com.pixelcontrols.bank.BankMode.paired(MainActivity.this) && !com.pixelcontrols.bank.BankMode.chosen(MainActivity.this).isEmpty()) {
                bankSetup();   // needs the one-time setup first: start it right away
                return;
            }
            com.pixelcontrols.bank.BankModeService.toggle(MainActivity.this);
            main.postDelayed(MainActivity.this::updateBankUi, 500);
        } })));
        content.addView(bankToggle, fullWidth());
        LinearLayout row = buttonRow();
        rowButton(row, "Apps to put away", click(new Runnable() { public void run() { showBankApps(); } }));
        bankSetup = rowButton(row, "Set up", click(new Runnable() { public void run() { bankSetup(); } }));
        content.addView(row, fullWidth());
        help(content, "For Aadhaar and banking apps that refuse to open (\"Security violation\"). Turn Bank mode on "
                + "before you open them: the apps chosen here are put away (their data stays), and developer options, USB and "
                + "Wireless debugging and accessibility services are switched off. Turn it off afterwards and everything comes "
                + "back as it was. Also on the Bank mode Quick Settings tile.\n\nNeeds Wi-Fi: Pixel Controls switches Wireless "
                + "debugging on for a few seconds to do this, then off again. The one-time setup pairs it with Wireless debugging "
                + "(a 6-digit code); debugging switches off again by itself when pairing is done, when you tap Cancel, or after "
                + "10 minutes. Android forgets the pairing if it isn't used for 7 days; Pixel Controls then asks you to set up again.\n\n"
                + "Apps to put away: apps that offer screen reading (accessibility) or were installed from outside the Play Store "
                + "are listed first; related apps (several versions of one app) are one entry. On this phone Aadhaar refuses while "
                + "Fermata is installed.");
        updateBankUi();
    }

    private void bankSetup() {
        com.pixelcontrols.bank.PairReceiver.start(this);
        Toast.makeText(this, "Tap Wireless debugging > Pair device with pairing code, then type the code in the notification",
                Toast.LENGTH_LONG).show();
        startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
    }

    private void updateBankUi() {
        if (bankStatus == null) return;
        java.util.Set<String> apps = com.pixelcontrols.bank.BankMode.current(this);
        boolean busy = com.pixelcontrols.bank.BankModeService.busy, on = com.pixelcontrols.bank.BankMode.active(this);
        boolean paired = com.pixelcontrols.bank.BankMode.paired(this), pairing = com.pixelcontrols.bank.PairReceiver.pending(this);
        String names = String.join(", ", com.pixelcontrols.bank.AppGroups.names(this, apps));
        boolean waiting = com.pixelcontrols.bank.BankMode.pendingRestore(this);
        if (!on && !busy) com.pixelcontrols.bank.BankMode.askShizuku();
        bankStatus.setText((busy ? com.pixelcontrols.bank.BankModeService.status
                : on ? "On: open Aadhaar or your bank app now. Turn off when you're done."
                : waiting ? "Off. " + String.join(", ", com.pixelcontrols.bank.AppGroups.names(this, com.pixelcontrols.bank.BankMode.putAway(this)))
                        + " come back by themselves on the next Wi-Fi (or tap Bring back now on Wi-Fi)" : "Off")
                + "\nWithout Wi-Fi: " + com.pixelcontrols.bank.BankMode.shizukuState()
                + "\nSetup: " + (pairing ? "waiting for the code in the notification" : paired ? "done" : apps.isEmpty() ? "not needed (no apps chosen)" : "needed")
                + "\nPuts away: " + (apps.isEmpty() ? "no apps (settings only)" : names));
        bankToggle.setText(busy ? "Working…" : on ? "Turn off" : waiting ? "Bring back now" : !paired && !apps.isEmpty() ? "Set up, then turn on" : "Turn on");
        bankToggle.setEnabled(!busy);
        bankToggle.setAlpha(busy ? 0.6f : 1f);
        bankSetup.setText(paired ? "Set up again" : "Set up");
        summary("Bank mode", busy ? "Working…" : on ? "On · turn off when done" : paired || apps.isEmpty() ? "Off · ready" : "Off · needs setup", on);
    }

    /** Apps Bank mode puts away. Related apps (same developer key and package family) are one entry; screen-reading and
     * sideloaded apps first (what banking apps object to). Built in the background: it reads every app's signature. */
    private void showBankApps() {
        Toast.makeText(this, "Reading your apps…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            final List<com.pixelcontrols.bank.AppGroups.Group> groups = com.pixelcontrols.bank.AppGroups.build(this);
            main.post(() -> showBankApps(groups));
        }).start();
    }

    private void showBankApps(final List<com.pixelcontrols.bank.AppGroups.Group> groups) {
        final Set<String> chosen = com.pixelcontrols.bank.BankMode.chosen(this);
        Collections.sort(groups, (x, y) -> {
            boolean cx = x.anyIn(chosen), cy = y.anyIn(chosen);
            if (cx != cy) return cx ? -1 : 1;
            int r = Integer.compare(x.rank(), y.rank());
            return r != 0 ? r : x.label.compareToIgnoreCase(y.label);
        });
        String[] labels = new String[groups.size()];
        boolean[] checked = new boolean[groups.size()];
        for (int i = 0; i < labels.length; i++) { labels[i] = groups.get(i).describe(); checked[i] = groups.get(i).anyIn(chosen); }
        final Set<String> result = new HashSet<>(chosen);
        new AlertDialog.Builder(this)
                .setTitle("Put away in Bank mode")
                .setMultiChoiceItems(labels, checked, (d, which, isChecked) -> {
                    for (String p : groups.get(which).pkgs) { if (isChecked) result.add(p); else result.remove(p); }
                })
                .setPositiveButton("Save", (d, w) -> {
                    if (com.pixelcontrols.bank.BankMode.active(this)) {
                        Toast.makeText(this, "Turn Bank mode off first, then change the list", Toast.LENGTH_LONG).show();
                        return;
                    }
                    // Apps since uninstalled have no box to untick; drop them so "Puts away" lists only real apps.
                    result.removeIf(p -> !com.pixelcontrols.bank.BankMode.installed(MainActivity.this, p));
                    com.pixelcontrols.bank.BankMode.setChosen(MainActivity.this, result);
                    updateBankUi();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Battery watch's exempt apps: never tracked (work apps and the like). Ticked ones first. */
    private void showExemptApps() {
        PackageManager pm = getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        final Map<String, String> apps = new LinkedHashMap<>();
        for (ResolveInfo ri : pm.queryIntentActivities(launcher, 0)) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            apps.put(pkg, ri.loadLabel(pm).toString());
        }
        final Set<String> exempt = com.pixelcontrols.battery.BatteryWatch.muted(this);
        for (String p : exempt) if (!apps.containsKey(p)) apps.put(p, com.pixelcontrols.battery.BatteryWatch.labelOf(this, p));
        final List<String> pkgs = new ArrayList<>(apps.keySet());
        Collections.sort(pkgs, (a, b) -> {
            boolean ea = exempt.contains(a), eb = exempt.contains(b);
            if (ea != eb) return ea ? -1 : 1;
            return apps.get(a).compareToIgnoreCase(apps.get(b));
        });
        String[] labels = new String[pkgs.size()];
        boolean[] checked = new boolean[pkgs.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = apps.get(pkgs.get(i));
            checked[i] = exempt.contains(pkgs.get(i));
        }
        final Set<String> result = new HashSet<>(exempt);
        new AlertDialog.Builder(this)
                .setTitle("Exempt from Battery watch")
                .setMultiChoiceItems(labels, checked, (d, which, isChecked) -> {
                    if (isChecked) result.add(pkgs.get(which)); else result.remove(pkgs.get(which));
                })
                .setPositiveButton("Save", (d, w) -> {
                    com.pixelcontrols.battery.BatteryWatch.setExempt(MainActivity.this, result);
                    Toast.makeText(MainActivity.this, result.size() + " app(s) exempt", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // --- View helpers ---

    private TextView body(String text) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        v.setTextColor(TEXT);
        v.setLineSpacing(dp(2), 1.3f);
        return v;
    }

    private TextView bodySmall(String text) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        v.setTextColor(DIM);
        v.setLineSpacing(dp(1), 1.3f);
        return v;
    }

    private Button button(LinearLayout parent, String text, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        stylePill(b, false);
        b.setOnClickListener(listener);
        parent.addView(b, fullWidth());
        return b;
    }

    private Button button(String text, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        stylePill(b, false);
        b.setOnClickListener(listener);
        return b;
    }

    private LinearLayout buttonRow() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setPadding(0, dp(2), 0, dp(2));
        return r;
    }

    private Button rowButton(LinearLayout row, String text, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        stylePill(b, false);
        b.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (row.getChildCount() > 0) lp.setMarginStart(dp(8));
        row.addView(b, lp);
        return b;
    }

    private LinearLayout.LayoutParams fullWidth() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        return lp;
    }

    private LinearLayout.LayoutParams fullWidthWithMargin() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        lp.bottomMargin = dp(2);
        return lp;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private static View.OnClickListener click(final Runnable r) {
        return new View.OnClickListener() { @Override public void onClick(View v) { r.run(); } };
    }

    // --- Logic methods (unchanged) ---

    @Override
    protected void onResume() {
        super.onResume();
        refreshHero();
        main.post(ticker);
        pollDaemon();
    }

    @Override
    protected void onPause() {
        super.onPause();
        main.removeCallbacks(ticker);
    }

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            refresh();
            if (++tick % 4 == 0) pollDaemon();
            main.postDelayed(this, 1500);
        }
    };

    private static AdblockVpnService instanceOrNull() {
        return AdblockVpnService.isRunning() ? AdblockVpnService.get() : null;
    }

    private void setAdblock(boolean on) {
        if (!on) {
            Adblock.stop(this);
        } else {
            Intent consent = Adblock.consentIntent(this);
            if (consent != null) startActivityForResult(consent, REQ_VPN);
            else Adblock.start(this);
        }
        main.postDelayed(new Runnable() { public void run() { refresh(); } }, 600);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VPN) {
            if (resultCode == RESULT_OK) Adblock.start(this);
            else Toast.makeText(this, "Adblock needs VPN permission", Toast.LENGTH_LONG).show();
            refresh();
        }
    }

    private boolean privateDnsBroken() {
        try {
            android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
            android.net.Network n = cm.getActiveNetwork();
            if (n == null) return false;
            android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            android.net.LinkProperties lp = cm.getLinkProperties(n);
            return lp != null && nc != null && lp.getPrivateDnsServerName() != null
                    && nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && !nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void fixDns() {
        new Thread(new Runnable() { public void run() {
            final boolean ok = Adblock.privateDnsFix(MainActivity.this);
            main.post(new Runnable() { public void run() {
                if (ok) {
                    Toast.makeText(MainActivity.this, "Private DNS set to Automatic", Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(MainActivity.this, "Tap Private DNS → Automatic → Save", Toast.LENGTH_LONG).show();
                    startActivity(new Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS));
                }
            } });
        } }).start();
    }

    /** One line for the Network doctor: connection type, validated or not, Private DNS mode. */
    private String networkSummary() {
        try {
            android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
            android.net.Network n = cm.getActiveNetwork();
            if (n == null) return "No connection right now";
            android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            String type = nc == null ? "Connected" : nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ? "Wi-Fi"
                    : nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) ? "Mobile data" : "Connected";
            if (nc != null && nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)) type += " (adblock filter on)";
            boolean ok = nc != null && nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
            String mode = android.provider.Settings.Global.getString(getContentResolver(), "private_dns_mode");
            String dns = "hostname".equals(mode) ? "Private DNS: " + android.provider.Settings.Global.getString(getContentResolver(), "private_dns_specifier")
                    : "off".equals(mode) ? "Private DNS: off" : "Private DNS: Automatic";
            return type + (ok ? ", internet OK" : ", checking internet…") + " · " + dns;
        } catch (RuntimeException e) {
            return "Internet OK";
        }
    }

    private void refresh() {
        if (lowSignalRuns != null) showLowSignalRuns();
        boolean broken = privateDnsBroken();
        if (doctor != null) {
            if (broken) {
                doctor.setText("⚠  No internet. Your Private DNS server can't be reached, and Android won't fall back to normal DNS.");
                doctor.setTextColor(BAD);
                doctor.setBackground(round(BAD_SOFT, 14, 0));
            } else {
                doctor.setText("✓  " + networkSummary());
                doctor.setTextColor(OK);
                doctor.setBackground(round(OK_SOFT, 14, 0));
            }
        }
        if (doctorFix != null) {
            doctorFix.setVisibility(broken ? View.VISIBLE : View.GONE);
        }
        updating = true;
        boolean active = Adblock.isActive(this);
        boolean vpnMode = Adblock.MODE_VPN.equals(Adblock.mode(this));
        if (adblockSwitch != null) adblockSwitch.setChecked(active);
        if (modeVpn != null) modeVpn.setChecked(vpnMode);
        if (modeDns != null) modeDns.setChecked(!vpnMode);
        if (videoSwitch != null) {
            videoSwitch.setChecked(!Adblock.videoCompat(this));
            videoSwitch.setEnabled(vpnMode);
        }
        if (adblockStatus != null) {
            // Will be set later in the method
        }
        boolean paused = Adblock.isPaused();
        if (pauseBtn != null) {
            pauseBtn.setText(paused ? "Resume now" : "Pause 10 min");
            pauseBtn.setEnabled(active && vpnMode);
            pauseBtn.setAlpha(active && vpnMode ? 1f : 0.45f);
        }
        updating = false;

        StringBuilder sb = new StringBuilder();
        if (!active) {
            sb.append("Off.");
        } else if (!vpnMode) {
            sb.append("On (Lite): all DNS → AdGuard DNS");
        } else {
            DnsFilterEngine e = AdblockVpnService.currentEngine();
            if (e == null) sb.append("Starting…");
            else {
                sb.append(paused ? "Paused. " : "On. ");
                sb.append(String.format(Locale.US, "%,d/%,d blocked", e.blockedQueries.get(), e.totalQueries.get()));
                int n = AdblockVpnService.listSize();
                if (n > 0) sb.append(String.format(Locale.US, " · %,d domains", n));
            }
            sb.append(String.format(Locale.US, " · %d bypass", Adblock.excludedApps(this).size()));
        }
        long upd = Adblock.listUpdatedAt(this);
        sb.append("\nBlocklist: HaGeZi Multi PRO, ")
                .append(upd == 0 ? "bundled" : "updated " + DateUtils.getRelativeTimeSpanString(upd));
        if (adblockStatus != null) adblockStatus.setText(sb);
        if (daemonStatus != null) daemonStatus.setText(daemonLine);
        Boolean up = daemonUp;
        if (daemonIcon != null) daemonIcon.setText(up == null ? "⚪" : up ? "🟢" : "🔴");
        if (daemonHeadline != null) daemonHeadline.setText(up == null ? "Helper daemon: checking…"
                : up ? "Helper daemon: running" : "Helper daemon: stopped");
        if (daemonStartBtn != null) { daemonStartBtn.setEnabled(up == null || !up); daemonStartBtn.setAlpha(daemonStartBtn.isEnabled() ? 1f : 0.45f); }
        if (daemonStopBtn != null) { daemonStopBtn.setEnabled(up == null || up); daemonStopBtn.setAlpha(daemonStopBtn.isEnabled() ? 1f : 0.45f); }
        updateAaModeUi();
        updateSoundUi();
        updatePhoneBrightnessUi();
        updateBankUi();
        summaries(active, vpnMode, paused);
    }

    private void summaries(boolean adblockOn, boolean vpnMode, boolean paused) {
        summary("Adblock", !adblockOn ? "Off" : !vpnMode ? "On · Lite (DNS)" : paused ? "Paused" : "On · Full filter", adblockOn && !paused);
        summary("DSLR", "Edit your latest photo", false);
        boolean auto = com.pixelcontrols.auto.Car.auto(this);
        summary("Android Auto", (auto ? "Wired automatically in the car" : "Automatic switch off")
                + (com.pixelcontrols.auto.Car.wifiOn(this) ? "" : " · Wi-Fi off"), auto);
        int profile = SoundProfileManager.getActiveProfile(this);
        summary("Sound Profile", SoundProfileManager.getProfileName(profile), false);
        boolean adaptive = AdaptiveBrightnessManager.isAdaptive(this);
        summary("Phone Brightness", (adaptive ? "Auto · " : "Manual · ") + AdaptiveBrightnessManager.getCurrentBrightnessPercent(this) + "%", false);
        boolean low = LowSignal.isActive(this);
        summary("Network", low ? "On: the app on screen gets the signal" : "Off", low);
        boolean watch = com.pixelcontrols.battery.BatteryWatch.enabled(this);
        summary("Battery watch", watch ? "Watching background apps" : "Off", watch);
    }

    private void soundProfile(int profile) {
        SoundProfileManager.Result r = SoundProfileManager.applyProfile(this, profile);
        if (r != SoundProfileManager.Result.OK) Toast.makeText(this, SoundProfileManager.message(r, profile), Toast.LENGTH_LONG).show();
    }

    private final Button[] soundButtons = new Button[3];

    private void updateSoundUi() {
        if (soundStatus == null) return;
        int profile = SoundProfileManager.getActiveProfile(this);
        // The profile on now is the filled button (Normal 0, Silent 1, Night 2).
        for (int i = 0; i < 3; i++) if (soundButtons[i] != null) stylePill(soundButtons[i], i == profile);
        refreshHero();
        soundStatus.setText("Active: " + SoundProfileManager.getProfileName(profile)
                + " — " + SoundProfileManager.getProfileDescription(profile));
    }

    private void updatePhoneBrightnessUi() {
        if (phoneBrightnessStatus == null) return;
        boolean canWrite = AdaptiveBrightnessManager.canWriteSettings(this);
        if (permBtn != null) {
            permBtn.setVisibility(canWrite ? View.GONE : View.VISIBLE);
        }
        boolean isAuto = AdaptiveBrightnessManager.isAdaptive(this);
        int curPct = AdaptiveBrightnessManager.getCurrentBrightnessPercent(this);
        int mPct = AdaptiveBrightnessManager.getManualBrightnessPercent(this);
        int lvl = Math.round(AutoBrightnessGuard.level(this) * 50);
        phoneBrightnessStatus.setText(isAuto
                ? "Phone: Auto · your level " + (lvl == 0 ? "standard" : (lvl > 0 ? "+" : "") + lvl)
                  + "\nThis bar sets how bright Auto is. The Quick Settings slider only changes the screen for the moment; Auto doesn't learn from it."
                : "Phone: Manual (" + curPct + "% · M: " + mPct + "%)");
        if (phoneAdaptiveSwitch != null && !updating) {
            phoneAdaptiveSwitch.setChecked(isAuto);
        }
        if (phoneBrightnessBar != null && !phoneBrightnessBar.isPressed()) {
            phoneBrightnessBar.setProgress(isAuto ? 50 + lvl : curPct);
        }
    }

    private void showRecent() {
        DnsFilterEngine e = AdblockVpnService.currentEngine();
        if (e == null) { Toast.makeText(this, "Enable Full filter first", Toast.LENGTH_SHORT).show(); return; }
        final List<DnsFilterEngine.BlockedEntry> list = e.recentBlocked();
        if (list.isEmpty()) { Toast.makeText(this, "Nothing blocked yet", Toast.LENGTH_SHORT).show(); return; }
        String[] items = new String[list.size()];
        long now = System.currentTimeMillis();
        for (int i = 0; i < items.length; i++) {
            DnsFilterEngine.BlockedEntry b = list.get(i);
            items[i] = b.domain + "\n   " + (b.app != null ? b.app + " · " : "")
                    + DateUtils.getRelativeTimeSpanString(b.time, now, DateUtils.SECOND_IN_MILLIS);
        }
        new AlertDialog.Builder(this)
                .setTitle("Recently blocked")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        final String dom = list.get(which).domain;
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle("Allow " + dom + "?")
                                .setMessage("Lookups for this domain (and subdomains) will no longer be blocked.")
                                .setPositiveButton("Allow", new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface d2, int w2) {
                                        Adblock.allowDomain(MainActivity.this, dom);
                                        Toast.makeText(MainActivity.this, dom + " allowed", Toast.LENGTH_SHORT).show();
                                    }
                                })
                                .setNegativeButton("Cancel", null)
                                .show();
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void showLookups() {
        DnsFilterEngine e = AdblockVpnService.currentEngine();
        if (e == null) { Toast.makeText(this, "Enable Full filter first", Toast.LENGTH_SHORT).show(); return; }
        final List<DnsFilterEngine.BlockedEntry> list = e.recentLookups();
        if (list.isEmpty()) { Toast.makeText(this, "No lookups yet", Toast.LENGTH_SHORT).show(); return; }
        String[] items = new String[list.size()];
        long now = System.currentTimeMillis();
        for (int i = 0; i < items.length; i++) {
            DnsFilterEngine.BlockedEntry b = list.get(i);
            items[i] = (b.blocked ? "⛔ " : "✓ ") + b.domain + "\n   " + (b.app != null ? b.app : "unknown") + " · "
                    + DateUtils.getRelativeTimeSpanString(b.time, now, DateUtils.SECOND_IN_MILLIS);
        }
        new AlertDialog.Builder(this)
                .setTitle("Recent lookups (⛔ = blocked)")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        final DnsFilterEngine.BlockedEntry b = list.get(which);
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle((b.blocked ? "Allow " : "Block ") + b.domain + "?")
                                .setMessage(b.blocked ? "Will no longer be blocked (including subdomains)."
                                        : "Will be blocked. If app breaks, come back and allow it.")
                                .setPositiveButton(b.blocked ? "Allow" : "Block", new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface d2, int w2) {
                                        if (b.blocked) Adblock.allowDomain(MainActivity.this, b.domain);
                                        else Adblock.blockDomain(MainActivity.this, b.domain);
                                        Toast.makeText(MainActivity.this, b.domain + (b.blocked ? " allowed" : " blocked"), Toast.LENGTH_SHORT).show();
                                    }
                                })
                                .setNegativeButton("Cancel", null)
                                .show();
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void showPacks() {
        final List<String> names = new ArrayList<>(com.pixelcontrols.adblock.AdblockDefaults.OTT_PACKS.keySet());
        final Set<String> off = Adblock.disabledPacks(this);
        String[] labels = new String[names.size()];
        boolean[] on = new boolean[names.size()];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = names.get(i) + "  (" + com.pixelcontrols.adblock.AdblockDefaults.OTT_PACKS.get(names.get(i)).size() + " servers)";
            on[i] = !off.contains(names.get(i));
        }
        new AlertDialog.Builder(this)
                .setTitle("OTT ad packs")
                .setMultiChoiceItems(labels, on, new DialogInterface.OnMultiChoiceClickListener() {
                    @Override public void onClick(DialogInterface d, int which, boolean checked) {
                        if (checked) off.remove(names.get(which)); else off.add(names.get(which));
                    }
                })
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        Adblock.setDisabledPacks(MainActivity.this, off);
                        Toast.makeText(MainActivity.this, Adblock.videoCompat(MainActivity.this)
                                ? "Saved. Packs apply when 'Maximum OTT ad blocking' is on." : "Saved", Toast.LENGTH_LONG).show();
                    }
                })
                .setNeutralButton("Note", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        new AlertDialog.Builder(MainActivity.this).setTitle("What packs do")
                                .setMessage("Packs block each app's separate ad/tracking servers. Turn off if app stops playing.\n\n"
                                        + "No YouTube/YouTube Music pack: ads from same servers as content. Live sports ads stitched into stream stay. Spotify/Gaana audio ads partly from main servers.")
                                .setPositiveButton("OK", null).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showUserBlocklist() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setMinLines(4);
        input.setHint("one domain per line, e.g.\nads.example.com");
        input.setText(Adblock.userBlocklistText(this));
        new AlertDialog.Builder(this)
                .setTitle("My blocked domains")
                .setView(input)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { Adblock.setUserBlocklistText(MainActivity.this, input.getText().toString()); }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showAllowlist() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setMinLines(4);
        input.setHint("one domain per line, e.g.\nexample.com");
        input.setText(Adblock.allowlistText(this));
        new AlertDialog.Builder(this)
                .setTitle("Always-allowed domains")
                .setView(input)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { Adblock.setAllowlistText(MainActivity.this, input.getText().toString()); }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void updateList() {
        Toast.makeText(this, "Downloading latest blocklist…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() { public void run() {
            String msg;
            try {
                msg = String.format(Locale.US, "Blocklist updated: %,d domains", Adblock.updateBlocklist(MainActivity.this));
            } catch (IOException e) {
                msg = "Update failed: " + e.getMessage();
            }
            final String m = msg;
            main.post(new Runnable() { public void run() { Toast.makeText(MainActivity.this, m, Toast.LENGTH_LONG).show(); refresh(); } });
        } }).start();
    }

    private void daemon(final String cmd, final boolean touchesDns) {
        new Thread(new Runnable() { public void run() {
            final Intent ask;
            final String r;
            if ("ON".equals(cmd) || "OFF".equals(cmd)) {
                boolean on = "ON".equals(cmd);
                LowSignal.Result res = on ? LowSignal.turnOn(MainActivity.this) : LowSignal.turnOff(MainActivity.this);
                ask = res.consent;
                r = LowSignal.describe(on, res);
            } else {
                String reply;
                boolean daemonOk;
                try {
                    reply = DaemonClient.send(cmd);
                    daemonOk = reply.startsWith("OK:");
                } catch (IOException e) {
                    reply = null;
                    daemonOk = false;
                }
                ask = null;
                r = reply != null ? reply : "Helper daemon isn't running.";
            }
            main.post(new Runnable() { public void run() {
                Toast.makeText(MainActivity.this, r, Toast.LENGTH_LONG).show();
                if (ask != null) startActivityForResult(ask, REQ_VPN);
                refresh();
            } });
            pollDaemon();
        } }).start();
    }

    private void pollDaemon() {
        new Thread(new Runnable() { public void run() {
            String line;
            try {
                String s = DaemonClient.send("STATUS");
                daemonUp = s.startsWith("STATUS:");
                if (daemonUp) LowSignal.flushPendingOff(MainActivity.this);
                line = DaemonClient.describeStatus(s);
            } catch (IOException e) {
                daemonUp = false;
                line = "Not running. Only its extras are off: 4G lock and Data Saver while charging."
                        + (LowSignal.isActive(MainActivity.this) ? "\nLow signal ON (app's own settings + DNS accelerator)" : "")
                        + (LowSignal.extrasPendingOff(MainActivity.this) ? "\n⚠ Data Saver + 4G lock from Low signal are still on: they're undone as soon as the helper runs." : "");
            }
            com.pixelcontrols.adblock.DnsFilterEngine eng = AdblockVpnService.currentEngine();
            if (eng != null && (eng.cacheHits.get() > 0 || eng.staleServed.get() > 0)) {
                line += String.format(Locale.US, "\nDNS accelerator: %,d cache hits, %,d stale served", eng.cacheHits.get(), eng.staleServed.get());
            }
            daemonLine = line;

            main.post(new Runnable() {
                public void run() {
                    refresh();
                }
            });
        } }).start();
    }

    private void copyToClipboard(String text, String toast) {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("pixelcontrols", text));
        Toast.makeText(this, toast, Toast.LENGTH_SHORT).show();
    }

    private void showStartOptions() {
        new AlertDialog.Builder(this)
                .setTitle("Start the helper")
                .setMessage("Plug the phone into your Mac with USB and run, in a Terminal:\n\n" + MAC_START + "\n\n"
                        + "It keeps running after you unplug, until the phone restarts. It only adds the 4G lock and Data Saver "
                        + "while charging; everything else works without it.")
                .setPositiveButton("Copy command", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { copyToClipboard(MAC_START, "Mac command copied"); }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void confirmStopDaemon() {
        new AlertDialog.Builder(this)
                .setTitle("Stop the helper daemon?")
                .setMessage("Its extras are undone (4G lock, Data Saver while charging). "
                        + "Everything else keeps working, including Low signal's own settings.")
                .setPositiveButton("Stop", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { stopHelperDaemon(); }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void stopHelperDaemon() {
        new Thread(new Runnable() { public void run() {
            String reply;
            try { reply = DaemonClient.send("SHUTDOWN"); } catch (IOException e) { reply = null; }
            final boolean ok = reply != null && reply.startsWith("OK:");
            main.post(new Runnable() { public void run() {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(MainActivity.this, ok ? "Stopping helper daemon…" : "Helper daemon isn't running", Toast.LENGTH_SHORT).show();
            } });
            main.postDelayed(new Runnable() { public void run() { pollDaemon(); } }, 2500);
            main.postDelayed(new Runnable() { public void run() { pollDaemon(); } }, 5000);
        } }).start();
    }

    /** What Pixel Controls saw in the car (plug-ins, Bluetooth, Wi-Fi switches), for troubleshooting. */
    private void showCarLog() {
        String log = com.pixelcontrols.auto.Car.logText(this).trim();
        TextView t = bodySmall(log.isEmpty() ? "Nothing yet: events appear here after you plug into the car." : log);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        t.setTextIsSelectable(true);
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        t.setPadding(pad, pad / 2, pad, 0);
        ScrollView sv = new ScrollView(this);
        sv.addView(t);
        new AlertDialog.Builder(this).setTitle("Car log").setView(sv).setPositiveButton("Close", null).show();
    }

    /** "Wired now" on a port saved as charging only: maybe a wrong answer earlier. Offer to fix it and go wired. */
    private void askChargingPort() {
        final com.pixelcontrols.auto.Ports.Entry e = com.pixelcontrols.auto.Car.currentEntry(this);
        if (e == null) {   // no data connection: really a charging-only port
            Toast.makeText(this, "This port has no data connection: use the car's Android Auto port for wired", Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle(e.name + " is saved as charging only")
                .setMessage("If this is actually the car's Android Auto port, switch it and go wired now.")
                .setPositiveButton("It's the Android Auto port", (d, w) -> {
                    com.pixelcontrols.auto.Ports.set(this, e, true);
                    if (com.pixelcontrols.auto.Car.wifiOn(this) && com.pixelcontrols.auto.Car.goWired(this))
                        Toast.makeText(this, "Saved. Wi-Fi off: wired Android Auto starts over the cable", Toast.LENGTH_SHORT).show();
                    updateAaModeUi();
                })
                .setNeutralButton("Car ports", (d, w) -> startActivity(new Intent(this, com.pixelcontrols.auto.CarPortsActivity.class)))
                .setNegativeButton("Keep", null).show();
    }

    private void updateAaModeUi() {
        if (aaModeStatus == null) return;
        boolean wifi = com.pixelcontrols.auto.Car.wifiOn(this), plugged = com.pixelcontrols.auto.Car.plugged(this);
        String car = com.pixelcontrols.auto.Car.prefs(this).getString("car", null);
        com.pixelcontrols.auto.Ports.Entry pe = plugged ? com.pixelcontrols.auto.Car.currentEntry(this) : null;
        aaModeStatus.setText(com.pixelcontrols.auto.Car.describe(this)
                + "\nCable: " + (plugged ? "plugged in" + (pe != null ? " (" + pe.name + ", " + (pe.aa ? "Android Auto" : "charging only") + ")" : "") : "not plugged in") + " · Wi-Fi: " + (wifi ? "on" : "off")
                + (car == null ? " · no car seen yet" : " · last car: " + car)
                + (com.pixelcontrols.auto.Car.kindsText(this).isEmpty() ? "" : "\nCars learned: " + com.pixelcontrols.auto.Car.kindsText(this)));
    }
}
