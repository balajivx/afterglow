package com.pixelcontrols.auto;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.pixelcontrols.R;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Car ports (Pixel Controls > Android Auto > Car ports): the port the phone is plugged into now, with one tap to call
 * it the Android Auto port or a charging-only port, and every saved port grouped by car, each with a switch, Rename and
 * Forget. Refreshes when the cable goes in or out.
 */
public class CarPortsActivity extends Activity {
    private LinearLayout root;
    private int BG, CARD, CARD2, TEXT, DIM, LINE, ACCENT, ACCENT_SOFT, ON_ACCENT, OK, OK_SOFT, WARN, WARN_SOFT;

    private final BroadcastReceiver power = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { root.postDelayed(CarPortsActivity.this::build, 2500); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (getActionBar() != null) getActionBar().hide();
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
        IntentFilter f = new IntentFilter(Intent.ACTION_POWER_CONNECTED);
        f.addAction(Intent.ACTION_POWER_DISCONNECTED);
        registerReceiver(power, f);
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { unregisterReceiver(power); } catch (Exception ignored) { }
    }

    private void build() {
        root.removeAllViews();
        header();
        nowCard();
        saved();
    }

    private void header() {
        LinearLayout h = new LinearLayout(this);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(0, dp(4), 0, dp(8));
        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(TypedValue.COMPLEX_UNIT_SP, 34);
        back.setTextColor(TEXT);
        back.setPadding(dp(4), 0, dp(14), dp(4));
        back.setOnClickListener(v -> finish());
        back.setContentDescription("Back");
        h.addView(back);
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(text("Car ports", 26, TEXT, true));
        t.addView(text("Which USB port is for Android Auto, per car", 14, DIM, false));
        h.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(h);
    }

    /** "Plugged in now": what the phone sees and what it's saved as, with the two buttons. */
    private void nowCard() {
        if (!Car.plugged(this)) {
            LinearLayout c = card();
            c.addView(text("Not plugged in", 16, TEXT, true));
            TextView s = text("Plug into a car's USB port and this card shows that port, so you can set it right here.", 13, DIM, false);
            s.setPadding(0, dp(4), 0, 0);
            c.addView(s);
            root.addView(c, full(12));
            return;
        }
        LinearLayout c = card();
        c.addView(label("PLUGGED IN NOW"));
        String key = Car.portKey(this), car = Ports.currentCar(this);
        boolean data = Car.dataLink(this);
        Ports.Entry e = Car.currentEntry(this);
        String name = e != null ? e.name + " · " : "";
        c.addView(text(name + Ports.describe(key), 17, TEXT, true));
        c.addView(text(car != null ? "In " + car : "No car connected over Bluetooth", 13, DIM, false));
        Car.Port port = Car.port(this);
        String status;
        if (!data) status = "No data connection: a charging-only port (nothing to choose)";
        else if (car == null) status = "Not in a car: ports are saved per car, so you can set this one when the phone is "
                + "connected to the car's Bluetooth (a computer or charger here is never saved)";
        else if (e != null) status = "Saved as " + (e.aa ? "the Android Auto port" : "charging only") + " · " + e.how;
        else if (port == Car.Port.ANDROID_AUTO) status = "Android Auto port (the car confirmed it) · not saved yet";
        else status = "Not saved yet: choose below";
        TextView st = text(status, 14, port == Car.Port.ANDROID_AUTO ? OK : port == Car.Port.CHARGING ? WARN : TEXT, false);
        st.setPadding(dp(12), dp(8), dp(12), dp(8));
        st.setBackground(round(port == Car.Port.ANDROID_AUTO ? OK_SOFT : port == Car.Port.CHARGING ? WARN_SOFT : CARD2, 12, 0));
        LinearLayout.LayoutParams sp = full(0);
        sp.topMargin = dp(10);
        c.addView(st, sp);
        if (data && car != null) {
            boolean aaNow = port == Car.Port.ANDROID_AUTO, known = e != null || port != Car.Port.UNKNOWN;
            c.addView(segmented(known && aaNow, known && !aaNow, aa -> {
                if (e != null) Ports.set(this, e, aa); else Car.learnPort(this, key, aa, Ports.CHOSEN);
                if (aa && Car.auto(this) && Car.wifiOn(this)) {
                    if (Car.goWired(this)) toast("Saved. Wi-Fi off: wired Android Auto starts over the cable");
                } else if (!aa && Car.wifiOffByUs(this)) {
                    Car.goWireless(this, false);
                    toast("Saved as charging only. Wi-Fi back on for wireless Android Auto");
                } else toast(aa ? "Saved as the Android Auto port" : "Saved as charging only");
                build();
            }), full(0));
        }
        root.addView(c, full(12));
    }

    /** Saved ports, one card per car. */
    private void saved() {
        List<Ports.Entry> all = Ports.all(this);
        root.addView(label("SAVED PORTS"));
        if (all.isEmpty()) {
            LinearLayout c = card();
            c.addView(text("No ports saved yet. The first time you plug into a car's USB port that has a data connection, "
                    + "Pixel Controls asks whether it's the Android Auto port; the answer appears here.", 13, DIM, false));
            root.addView(c, full(12));
            return;
        }
        Map<String, List<Ports.Entry>> byCar = new LinkedHashMap<>();
        String now = Ports.currentCar(this);
        if (now != null) byCar.put(now, new ArrayList<>());       // the car you're in first
        for (Ports.Entry e : all) {
            String k = e.car == null ? "" : e.car;
            if (!byCar.containsKey(k)) byCar.put(k, new ArrayList<>());
            byCar.get(k).add(e);
        }
        String nowKey = Car.plugged(this) && Car.dataLink(this) ? Car.portKey(this) : null;
        for (Map.Entry<String, List<Ports.Entry>> g : byCar.entrySet()) {
            if (g.getValue().isEmpty()) continue;
            LinearLayout c = card();
            c.addView(text(g.getKey().isEmpty() ? "Car not recorded (saved before 2.9)" : g.getKey(), 15, DIM, true));
            for (Ports.Entry e : g.getValue()) c.addView(row(e, e.key.equals(nowKey) && Ports.same(e.car, now)));
            root.addView(c, full(12));
        }
        Button all2 = pill("Forget all ports", false);
        all2.setTextColor(WARN);
        all2.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Forget all car ports?")
                .setMessage("You'll be asked again the next time you plug into each port.")
                .setPositiveButton("Forget all", (d, w) -> { Ports.forgetAll(this); build(); })
                .setNegativeButton("Cancel", null).show());
        root.addView(all2, full(0));
    }

    private View row(Ports.Entry e, boolean inUse) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(0, dp(12), 0, dp(4));
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(text(e.name + (inUse ? "  · in use" : ""), 16, TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
        TextView badge = text(e.aa ? "Android Auto" : "Charging only", 12, e.aa ? OK : WARN, true);
        badge.setPadding(dp(10), dp(3), dp(10), dp(3));
        badge.setBackground(round(e.aa ? OK_SOFT : WARN_SOFT, 10, 0));
        top.addView(badge);
        r.addView(top);
        String when = e.seen > 0 ? "last used " + DateUtils.getRelativeTimeSpanString(e.seen, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) : "";
        r.addView(text(Ports.describe(e.key) + " · " + e.how + (when.isEmpty() ? "" : " · " + when), 12, DIM, false));
        r.addView(segmented(e.aa, !e.aa, aa -> {
            if (aa == e.aa && e.chosen()) return;
            Ports.set(this, e, aa);
            if (inUse && !aa && Car.wifiOffByUs(this)) Car.goWireless(this, false);
            toast(e.name + ": " + (aa ? "Android Auto port" : "charging only"));
            build();
        }), full(0));
        LinearLayout acts = new LinearLayout(this);
        Button ren = pill("Rename", false), fg = pill("Forget", false);
        ren.setOnClickListener(v -> {
            EditText in = new EditText(this);
            in.setText(e.name);
            in.setSelectAllOnFocus(true);
            in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            new AlertDialog.Builder(this).setTitle("Name this port").setMessage("e.g. Console, Armrest, Rear")
                    .setView(in).setPositiveButton("Save", (d, w) -> {
                        String n = in.getText().toString().trim();
                        if (!n.isEmpty()) { Ports.rename(this, e, n); build(); }
                    }).setNegativeButton("Cancel", null).show();
        });
        fg.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Forget " + e.name + "?")
                .setMessage("You'll be asked again the next time you plug into it.")
                .setPositiveButton("Forget", (d, w) -> { Ports.forget(this, e); build(); })
                .setNegativeButton("Cancel", null).show());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        acts.addView(ren, lp);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, -2, 1);
        lp2.setMarginStart(dp(8));
        acts.addView(fg, lp2);
        LinearLayout.LayoutParams ap = full(0);
        ap.topMargin = dp(6);
        r.addView(acts, ap);
        View line = new View(this);
        line.setBackgroundColor(LINE);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
        ll.topMargin = dp(12);
        r.addView(line, ll);
        return r;
    }

    private interface Pick { void pick(boolean aa); }

    /** [ Android Auto ][ Charging only ]: the chosen one filled. */
    private View segmented(boolean aaOn, boolean chOn, Pick p) {
        LinearLayout s = new LinearLayout(this);
        s.setPadding(0, dp(10), 0, 0);
        Button aa = pill("Android Auto", aaOn), ch = pill("Charging only", chOn);
        aa.setOnClickListener(v -> p.pick(true));
        ch.setOnClickListener(v -> p.pick(false));
        s.addView(aa, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMarginStart(dp(8));
        s.addView(ch, lp);
        return s;
    }

    // ---- look (same palette as the main screen)

    private void palette() {
        boolean night = com.pixelcontrols.ui.Theme.isDark(this);
        if (night) {
            BG = 0xFF0B0E13; CARD = 0xFF151A22; CARD2 = 0xFF1E2530; TEXT = 0xFFE9ECF2; DIM = 0xFF98A1B0; LINE = 0xFF232A35;
            ACCENT = 0xFF8AB4F8; ACCENT_SOFT = 0x338AB4F8; ON_ACCENT = 0xFF0B1E3B;
            OK = 0xFF81C995; OK_SOFT = 0x2681C995; WARN = 0xFFFDD663; WARN_SOFT = 0x26FDD663;
        } else {
            BG = 0xFFF3F5FA; CARD = 0xFFFFFFFF; CARD2 = 0xFFF1F3F8; TEXT = 0xFF161A22; DIM = 0xFF5E6572; LINE = 0xFFE3E7ED;
            ACCENT = 0xFF1A73E8; ACCENT_SOFT = 0x1F1A73E8; ON_ACCENT = 0xFFFFFFFF;
            OK = 0xFF1E8E3E; OK_SOFT = 0x1A1E8E3E; WARN = 0xFFA35A00; WARN_SOFT = 0x22F29900;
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

    private TextView label(String s) {
        TextView t = text(s, 12, ACCENT, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(4), dp(10), 0, dp(8));
        return t;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        c.setBackground(round(CARD, 22, LINE));
        return c;
    }

    private Button pill(String s, boolean filled) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setTextColor(filled ? ON_ACCENT : ACCENT);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(filled ? 0x40FFFFFF : ACCENT_SOFT),
                round(filled ? ACCENT : ACCENT_SOFT, 20, 0), null));
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        return b;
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

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
