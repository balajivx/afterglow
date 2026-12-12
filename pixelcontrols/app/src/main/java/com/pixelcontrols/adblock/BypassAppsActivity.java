package com.pixelcontrols.adblock;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;

/**
 * Bypass apps (Pixel Controls > Adblock > Bypass apps): which apps skip the filter, and so stay online and untouched
 * while Low signal is on. Payment and banking apps go here: they refuse to work when they see a VPN. A search box,
 * the apps bypassing now at the top, then every app; flip as many as you like, saved once on leaving the page (each
 * save rebuilds the VPN, so not one per tap).
 */
public class BypassAppsActivity extends Activity {
    private int BG, CARD, CARD2, TEXT, DIM, LINE, ACCENT, ACCENT_SOFT;

    /** One installed app. */
    private static final class App {
        final String pkg, name, lower;
        final Drawable icon;
        App(String pkg, String name, Drawable icon) {
            this.pkg = pkg;
            this.name = name;
            this.icon = icon;
            this.lower = (name + " " + pkg).toLowerCase(Locale.ROOT);
        }
    }

    private final List<App> apps = new ArrayList<>();
    /** What the list shows: a String is a section heading, an App a row. */
    private final List<Object> rows = new ArrayList<>();
    private Set<String> saved, chosen;
    /** The apps bypassing when the page opened (or the search last changed), kept in the top section while flipped. */
    private final Set<String> top = new HashSet<>();
    private String query = "";
    private TextView count;
    private final Adapter adapter = new Adapter();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (getActionBar() != null) getActionBar().hide();
        palette();
        saved = Adblock.excludedApps(this);
        chosen = new HashSet<>(saved);
        top.addAll(chosen);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(BG);
        root.setPadding(dp(16), dp(12), dp(16), 0);
        root.addView(header());
        root.addView(search(), full(8));
        count = text("", 13, DIM, false);
        count.setPadding(dp(4), 0, 0, dp(4));
        root.addView(count);

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setSelector(android.R.color.transparent);
        list.setClipToPadding(false);
        list.setPadding(0, 0, 0, dp(24));
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, pos, id) -> {
            Object o = rows.get(pos);
            if (o instanceof App) flip((App) o);
        });
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);

        count.setText("Loading apps…");
        Executors.newSingleThreadExecutor().execute(this::load);
    }

    /** Every launchable app (the manifest's <queries> lets us see them), with names and icons; off the main thread. */
    private void load() {
        PackageManager pm = getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<App> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : pm.queryIntentActivities(launcher, 0)) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
            Drawable icon;
            try { icon = ri.activityInfo.applicationInfo.loadIcon(pm); } catch (Exception e) { icon = null; }
            out.add(new App(pkg, ri.loadLabel(pm).toString(), icon));
        }
        Collections.sort(out, (a, c) -> a.name.compareToIgnoreCase(c.name));
        runOnUiThread(() -> {
            if (isFinishing()) return;
            apps.clear();
            apps.addAll(out);
            rebuild();
        });
    }

    private void flip(App a) {
        if (!chosen.remove(a.pkg)) chosen.add(a.pkg);
        adapter.notifyDataSetChanged();
        updateCount();
    }

    /** The rows for the current search: "BYPASSING" then "ALL APPS" (the rest). */
    private void rebuild() {
        rows.clear();
        List<App> on = new ArrayList<>(), rest = new ArrayList<>();
        for (App a : apps) {
            if (!query.isEmpty() && !a.lower.contains(query)) continue;
            (top.contains(a.pkg) ? on : rest).add(a);
        }
        if (!on.isEmpty()) {
            rows.add("BYPASSING");
            rows.addAll(on);
        }
        if (!rest.isEmpty()) {
            rows.add(query.isEmpty() ? "ALL APPS" : on.isEmpty() ? "MATCHES" : "OTHER MATCHES");
            rows.addAll(rest);
        }
        if (rows.isEmpty()) rows.add("NO APP MATCHES “" + query + "”");
        adapter.notifyDataSetChanged();
        updateCount();
    }

    private void updateCount() {
        if (apps.isEmpty()) return;
        int n = 0;
        for (App a : apps) if (chosen.contains(a.pkg)) n++;
        String s = n + (n == 1 ? " app bypasses" : " apps bypass") + " the filter";
        if (!chosen.equals(saved)) s += " · saved when you leave";
        count.setText(s);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (chosen.equals(saved)) return;
        Adblock.setExcludedApps(this, chosen);   // rebuilds the VPN once, with the new list
        saved = new HashSet<>(chosen);
        Toast.makeText(this, "Saved. Bypassing apps skip the filter and can't see the VPN.", Toast.LENGTH_SHORT).show();
    }

    // ---- views

    private View header() {
        LinearLayout h = new LinearLayout(this);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(0, dp(4), 0, dp(10));
        TextView back = text("‹", 34, TEXT, false);
        back.setPadding(dp(4), 0, dp(14), dp(4));
        back.setOnClickListener(v -> finish());
        back.setContentDescription("Back");
        h.addView(back);
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(text("Bypass apps", 26, TEXT, true));
        t.addView(text("Skip the filter and Low signal. For payment and banking apps, which stop working when they "
                + "see a VPN.", 14, DIM, false));
        h.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        return h;
    }

    private View search() {
        EditText e = new EditText(this);
        e.setHint("Search apps");
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        e.setTextColor(TEXT);
        e.setHintTextColor(DIM);
        e.setPadding(dp(16), dp(12), dp(16), dp(12));
        e.setBackground(round(CARD2, 24, 0));
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                query = s.toString().trim().toLowerCase(Locale.ROOT);
                // a new search regroups: what's switched on now goes to the top
                top.clear();
                top.addAll(chosen);
                rebuild();
            }
        });
        return e;
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int i) { return rows.get(i) instanceof App ? 1 : 0; }
        @Override public boolean isEnabled(int i) { return rows.get(i) instanceof App; }

        @Override
        public View getView(int i, View v, ViewGroup parent) {
            Object o = rows.get(i);
            if (!(o instanceof App)) {
                TextView t = v instanceof TextView ? (TextView) v : label();
                t.setText((String) o);
                return t;
            }
            App a = (App) o;
            Row r = v != null && v.getTag() instanceof Row ? (Row) v.getTag() : new Row();
            r.icon.setImageDrawable(a.icon);
            r.name.setText(a.name);
            r.pkg.setText(a.pkg);
            boolean on = chosen.contains(a.pkg);
            r.sw.setChecked(on);
            r.view.setBackground(round(on ? ACCENT_SOFT : CARD, 16, on ? 0 : LINE));
            r.outer.setContentDescription(a.name + (on ? ", bypasses the filter" : ", filtered"));
            return r.outer;
        }
    }

    /** An app row: icon, name over package, switch. The row takes the tap; the switch only shows the state. */
    private final class Row {
        /** Holds the card with a small gap under it. */
        final android.widget.FrameLayout outer = new android.widget.FrameLayout(BypassAppsActivity.this);
        final LinearLayout view = new LinearLayout(BypassAppsActivity.this);
        final ImageView icon = new ImageView(BypassAppsActivity.this);
        final TextView name = text("", 16, TEXT, true), pkg = text("", 12, DIM, false);
        final Switch sw = new Switch(BypassAppsActivity.this);

        Row() {
            view.setGravity(Gravity.CENTER_VERTICAL);
            view.setPadding(dp(12), dp(10), dp(12), dp(10));
            outer.setTag(this);
            outer.setPadding(0, 0, 0, dp(6));
            outer.addView(view, new android.widget.FrameLayout.LayoutParams(-1, -2));
            outer.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1, -2));
            view.addView(icon, new LinearLayout.LayoutParams(dp(36), dp(36)));
            LinearLayout t = new LinearLayout(BypassAppsActivity.this);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setPadding(dp(12), 0, dp(8), 0);
            name.setSingleLine(true);
            pkg.setSingleLine(true);
            t.addView(name);
            t.addView(pkg);
            view.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            sw.setClickable(false);
            sw.setFocusable(false);
            sw.setThumbTintList(ColorStateList.valueOf(ACCENT));
            view.addView(sw);
        }
    }

    // ---- look (as Car ports)

    private void palette() {
        boolean night = com.pixelcontrols.ui.Theme.isDark(this);
        if (night) {
            BG = 0xFF0B0E13; CARD = 0xFF151A22; CARD2 = 0xFF1E2530; TEXT = 0xFFE9ECF2; DIM = 0xFF98A1B0; LINE = 0xFF232A35;
            ACCENT = 0xFF8AB4F8; ACCENT_SOFT = 0x338AB4F8;
        } else {
            BG = 0xFFF2F4F8; CARD = 0xFFFFFFFF; CARD2 = 0xFFE6E9EF; TEXT = 0xFF1B1F27; DIM = 0xFF5E6572; LINE = 0xFFE3E7ED;
            ACCENT = 0xFF1A73E8; ACCENT_SOFT = 0x1F1A73E8;
        }
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        if (!night) getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }

    private TextView label() {
        TextView t = text("", 12, ACCENT, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(4), dp(14), 0, dp(6));
        return t;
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
}
