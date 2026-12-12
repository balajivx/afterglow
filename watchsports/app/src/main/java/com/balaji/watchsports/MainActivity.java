package com.balaji.watchsports;

import android.app.Activity;
import android.content.ComponentName;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester;

import java.util.List;

/**
 * The full picture on the wrist: India cricket, Arsenal, Formula 1, each with what's live, next and last, in
 * the watch face's colours. Built in code; it reloads every time it's opened, and nudges the watch-face
 * widget to show the same. Tapping a card opens its details (DetailActivity).
 */
public class MainActivity extends Activity {
    static final int RED = 0xFFDB0007, YELLOW = 0xFFFFD600, WHITE = 0xFFFFFFFF, DIM = 0xFFA8A8A8, CARD = 0xFF1C1C1E;
    static final int INDIA_BLUE = 0xFF2F6FEB;
    private LinearLayout list;
    private ScrollView scroll;
    private Visuals.LapRing ring;
    private Feed.Item heroItem;
    private final android.os.Handler tick = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable ticker;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF000000);
        scroll.setVerticalScrollBarEnabled(false);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        int side = dp(22);
        list.setPadding(side, dp(34), side, dp(48)); // a round screen: room at the top and bottom
        scroll.addView(list);
        // The lap ring sits behind the list, round the screen's edge, and stays put while the list scrolls.
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        scroll.setBackgroundColor(0x00000000);
        ring = new Visuals.LapRing(this);
        root.addView(ring, new android.widget.FrameLayout.LayoutParams(-1, -1));
        root.addView(scroll, new android.widget.FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        list.addView(text("Loading…", 15, DIM, false, Gravity.CENTER));
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1); // for the Moments buzz
        }
    }

    /** The crown scrolls the list, as in the watch's own apps. */
    @Override
    public boolean dispatchGenericMotionEvent(android.view.MotionEvent e) {
        return crown(this, scroll, e) || super.dispatchGenericMotionEvent(e);
    }

    static boolean crown(Activity a, ScrollView scroll, android.view.MotionEvent e) {
        if (scroll == null || e.getAction() != android.view.MotionEvent.ACTION_SCROLL
                || !e.isFromSource(android.view.InputDevice.SOURCE_ROTARY_ENCODER)) return false;
        float d = -e.getAxisValue(android.view.MotionEvent.AXIS_SCROLL)
                * android.view.ViewConfiguration.get(a).getScaledVerticalScrollFactor();
        scroll.smoothScrollBy(0, Math.round(d));
        return true;
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (ticker != null) tick.removeCallbacks(ticker); // nothing runs once the app is left
        tick.removeCallbacks(liveReload);
    }

    /** The time, small, at the top of the round screen (it scrolls away with the list). */
    static TextView clock(android.content.Context c) {
        android.widget.TextClock t = new android.widget.TextClock(c);
        t.setFormat24Hour("HH:mm");
        t.setFormat12Hour("h:mm");
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTextColor(DIM);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, 0, 0, dp(c, 6));
        return t;
    }

    /** While the app is on screen and a favourite is in play: reload that sport every minute (Live mode or not;
     *  the screen is on anyway, and the app stops when it's left). */
    static final long OPEN_RELOAD_MS = 60_000L;
    private final Runnable liveReload = () -> new Thread(() -> {
        long now = System.currentTimeMillis();
        java.util.Set<Integer> sports = LiveMode.due(Feed.cached(getCacheDir(), true), now);
        if (sports.isEmpty()) return;
        List<Feed.Item> items = Feed.load(getCacheDir(), true, sports);
        if (Feed.lastFetched > 0) {
            Moments.check(this, items);
            getSharedPreferences("fetch", MODE_PRIVATE).edit().putLong("appAt", now).apply();
            ComplicationDataSourceUpdateRequester.create(this, new ComponentName(this, NextUpComplication.class)).requestUpdateAll();
        }
        runOnUiThread(() -> { if (!isFinishing()) { int y = scroll.getScrollY(); show(items); scroll.post(() -> scroll.scrollTo(0, y)); planLive(items); } });
    }).start();

    private void planLive(List<Feed.Item> items) {
        tick.removeCallbacks(liveReload);
        if (!LiveMode.due(items, System.currentTimeMillis()).isEmpty()) tick.postDelayed(liveReload, OPEN_RELOAD_MS);
    }

    @Override
    protected void onResume() {
        super.onResume();
        LiveMode.resume(this);
        BatteryGuard.schedule(this);
        // The last scores straight away, then everything fresh from the feeds (every time the app opens).
        List<Feed.Item> kept = Feed.cached(getCacheDir(), true);
        if (!kept.isEmpty()) show(kept);
        new Thread(() -> {
            List<Feed.Item> items = Feed.load(getCacheDir(), true);
            if (Feed.lastFetched > 0) Moments.check(this, items); // fresh news since the last look: buzz for it
            runOnUiThread(() -> { show(items); planLive(items); });
            // Trigger complication refresh with fresh data
            // Everything was just fetched and cached: the widget shows it without going online again.
            long now = System.currentTimeMillis();
            getSharedPreferences("fetch", MODE_PRIVATE).edit().putLong("appAt", now).putLong("at", now).apply();
            ComplicationDataSourceUpdateRequester.create(this, new ComponentName(this, NextUpComplication.class)).requestUpdateAll();
            // While the app is open the network is surely allowed: fetch a due month of face photos now.
            if (Wallpapers.refresh(this, now)) WallpaperComplication.redraw(this);
        }).start();
    }

    private void show(List<Feed.Item> items) {
        list.removeAllViews();
        if (ticker != null) tick.removeCallbacks(ticker);
        list.addView(clock(this));
        if (items.isEmpty()) {
            list.addView(text("Couldn't reach the scores. Is the phone or Wi-Fi connected?", 14, DIM, false, Gravity.CENTER));
            return;
        }

        // Get all live matches for cycling
        List<Feed.Item> liveMatches = Feed.liveMatches(items);
        if (!liveMatches.isEmpty()) {
            // Cycle through live matches every 30 seconds
            long now = System.currentTimeMillis();
            int index = (int)((now / 30_000L) % liveMatches.size());
            heroItem = liveMatches.get(index);
            ring.set(Ring.of(heroItem, now), accent(heroItem.sport));
            hero(heroItem);

            // Update hero card every 30 seconds for cycling
            ticker = () -> {
                long t = System.currentTimeMillis();
                List<Feed.Item> curLive = Feed.liveMatches(items, t);
                if (curLive.isEmpty()) {
                    runOnUiThread(() -> show(items));
                    return;
                }
                int newIndex = (int)((t / 30_000L) % curLive.size());
                Feed.Item newHero = curLive.get(newIndex);
                if (newHero != heroItem) {
                    heroItem = newHero;
                    ring.set(Ring.of(heroItem, t), accent(heroItem.sport));
                    runOnUiThread(() -> {
                        list.removeAllViews();
                        list.addView(clock(this));
                        hero(heroItem);
                        // Re-add other sections
                        mainHeader("★  MY FAVOURITES", RED);
                        section("India & IPL cricket", Feed.CRICKET, RED, items);
                        section("Arsenal", Feed.FOOTBALL, RED, items);
                        section("Formula 1", Feed.F1, YELLOW, items);
                        mainHeader("OTHER SCORES", WHITE);
                        otherSection(items);
                        settings();
                    });
                }
                tick.postDelayed(ticker, 30_000);
            };
            tick.postDelayed(ticker, 30_000);
        } else {
            // No live matches - use headline logic
            Feed.Item h = Feed.headline(items, System.currentTimeMillis());
            heroItem = h;
            ring.set(h == null ? null : Ring.of(h, System.currentTimeMillis()), h == null ? RED : accent(h.sport));
            if (h != null) hero(h);
        }

        // Section 1: My Favorites
        mainHeader("★  MY FAVOURITES", RED);
        section("India & IPL cricket", Feed.CRICKET, RED, items);
        section("Arsenal", Feed.FOOTBALL, RED, items);
        section("Formula 1", Feed.F1, YELLOW, items);

        // Section 2: Other Scores
        mainHeader("OTHER SCORES", WHITE);
        otherSection(items);
        settings();
    }

    /** The one setting: the Moments buzz (wickets and results). */
    private void settings() {
        mainHeader("SETTINGS", DIM);
        android.widget.Switch buzz = new android.widget.Switch(this);
        buzz.setText("Buzz for wickets & results");
        buzz.setTextColor(WHITE);
        buzz.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        buzz.setChecked(Moments.on(this));
        buzz.setOnCheckedChangeListener((v, on) ->
                getSharedPreferences("moments", MODE_PRIVATE).edit().putBoolean("on", on).apply());
        list.addView(buzz);
        list.addView(text("India take a wicket: two taps · India lose one: a long buzz · results: three taps", 11, DIM, false, Gravity.START));

        android.widget.Switch live = new android.widget.Switch(this);
        live.setText("Live mode: scores every 2 min");
        live.setTextColor(WHITE);
        live.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        live.setChecked(LiveMode.on(this));
        live.setOnCheckedChangeListener((v, on) -> {
            LiveMode.set(this, on);
            if (on) android.widget.Toast.makeText(this, LiveMode.describe(this), android.widget.Toast.LENGTH_LONG).show();
        });
        list.addView(live);
        list.addView(text("For the matches you care about: the face follows whichever favourite is live (India, Arsenal, F1) every 2 min instead of 15-30, and switches itself off when that match ends. With none live it waits and reminds you hourly (quietly at night). Uses more battery while a match is on. To follow one particular match (any sport here), open it and tap Live scores.", 11, DIM, false, Gravity.START));

        android.widget.Switch guard = new android.widget.Switch(this);
        guard.setText("Battery watchdog");
        guard.setTextColor(WHITE);
        guard.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        guard.setChecked(BatteryGuard.on(this));
        guard.setOnCheckedChangeListener((v, on) -> BatteryGuard.set(this, on));
        list.addView(guard);
        list.addView(text("Tells you if Wireless debugging is left on, Wi-Fi stays on with your phone nearby, or the watch drains fast while idle. Quiet at night unless severe. No battery cost.", 11, DIM, false, Gravity.START));
    }

    /** F1 extras for a card: the weekend's stations (next race) or the Ferraris on the grid (last race). */
    private void f1Extras(LinearLayout card, Feed.Item i) {
        if (i.sport != Feed.F1) return;
        if (!i.past) {
            List<Weekend.Station> st = Weekend.parse(i.sessions);
            if (st.size() > 1) card.addView(new Visuals.WeekendLine(this, st, System.currentTimeMillis()));
        } else {
            java.util.Map<String, Integer> f = Visuals.ferraris(i.body);
            if (!f.isEmpty()) card.addView(new Visuals.GridStrip(this, f));
        }
    }

    // ---- The hero: the one thing that matters now, big, in its team's colours

    /** India blue for cricket, Arsenal red, Ferrari yellow for F1. */
    static int accent(int sport) {
        return sport == Feed.CRICKET ? INDIA_BLUE : sport == Feed.F1 ? YELLOW : RED;
    }

    /** A team's colour for its badge: the ones followed in theirs, everyone else in grey. */
    private static int teamColour(String abbr) {
        switch (abbr) {
            case "IND": return INDIA_BLUE;
            case "ARS": return RED;
            case "NZ": case "NEW": return 0xFF3A3A3C;
            default: return 0xFF48484A;
        }
    }

    /** "Newcastle United" -> "NEW", "Arsenal" -> "ARS", "NZ" stays. */
    private static String abbr(String team) {
        String t = team.trim();
        if (t.contains("Arsenal")) return "ARS";
        if (t.length() <= 4 && t.equals(t.toUpperCase(java.util.Locale.UK))) return t;
        String letters = t.replaceAll("[^A-Za-z]", "");
        return letters.substring(0, Math.min(3, letters.length())).toUpperCase(java.util.Locale.UK);
    }

    private void hero(Feed.Item h) {
        int accent = accent(h.sport);
        long now = System.currentTimeMillis();
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(12), dp(10), dp(12), dp(12));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{(accent & 0x00FFFFFF) | 0x66000000, CARD});
        bg.setCornerRadius(dp(22));
        if (h.live) bg.setStroke(dp(2), accent);
        card.setBackground(bg);

        String sport = h.sport == Feed.CRICKET ? "INDIA CRICKET" : h.sport == Feed.FOOTBALL ? "ARSENAL" : "FORMULA 1";
        boolean inPlay = h.live && h.resume <= now;
        String state = h.live ? (h.resume > now ? "STUMPS" : "LIVE") : h.past ? "RESULT" : "NEXT UP";
        LinearLayout stateRow = new LinearLayout(this);
        stateRow.setGravity(Gravity.CENTER);
        if (inPlay) stateRow.addView(Visuals.pulse(this, accent == YELLOW ? RED : accent)); // breathing LIVE dot
        stateRow.addView(text(state + "  ·  " + sport, 11, inPlay ? accent : DIM, true, Gravity.CENTER));
        card.addView(stateRow);

        // Badges: "NZ  v  IND" as two coloured discs (F1: the race name only)
        String[] sides = h.head.split(" v | [0-9]+–[0-9]+ ");
        if (h.sport != Feed.F1 && sides.length == 2) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER);
            row.setPadding(0, dp(8), 0, dp(4));
            row.addView(badge(abbr(sides[0])));
            row.addView(text("  v  ", 13, DIM, true, Gravity.CENTER));
            row.addView(badge(abbr(sides[1])));
            card.addView(row);
        } else {
            // F1: the circuit itself, drawn in Ferrari yellow (outlines from bacinger/f1-circuits, MIT)
            int track = NextUpComplication.trackIcon(this, h.circuit, "track_");
            if (h.sport == Feed.F1 && track != 0) {
                android.widget.ImageView map = new android.widget.ImageView(this);
                map.setImageResource(track);
                map.setColorFilter(YELLOW);
                LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(dp(84), dp(84));
                mp.gravity = Gravity.CENTER_HORIZONTAL;
                mp.topMargin = dp(4);
                card.addView(map, mp);
            }
            TextView t = text(h.head, 15, WHITE, true, Gravity.CENTER);
            t.setPadding(0, dp(6), 0, dp(2));
            card.addView(t);
        }

        // The big line: the score in play, the countdown to what's next, or the result
        String big, small;
        if (h.live && h.sport == Feed.CRICKET && h.body != null && h.body.matches(".*\\d.*")) {
            String first = h.body.split("  ·  ")[0];                 // "NZ 243/5 (82 ov)"
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\S+)\\s+([0-9/&\\s]+?)\\s*(\\((.*)\\))?$").matcher(first);
            if (m.find()) {
                big = m.group(2).trim();
                small = m.group(1) + (m.group(4) != null ? "  ·  " + m.group(4) : "");
            } else {
                big = h.shortText;
                small = first;
            }
            String rest = h.body.contains("  ·  ") ? h.body.substring(h.body.indexOf("  ·  ") + 5) : "";
            if (!rest.isEmpty()) small += "\n" + rest;
            if (h.resume > now) small += "\nPlay resumes in " + until(h.resume, now);
            else if (h.resume > 0) small += "\nDay " + ((h.resume - h.time + 30 * 60_000L) / (24 * 3600_000L) + 1) + " under way";
        } else if (!h.live && !h.past && h.time > now) {
            big = until(h.time, now);
            small = h.body;
        } else {
            big = h.shortText;
            small = h.body;
        }
        TextView bigView = text(big, h.sport == Feed.CRICKET && h.live ? 38 : 30, WHITE, true, Gravity.CENTER);
        bigView.setIncludeFontPadding(false);
        card.addView(bigView);
        TextView smallView = text(small, 12, h.live ? YELLOW : DIM, false, Gravity.CENTER);
        smallView.setPadding(0, dp(2), 0, 0);
        card.addView(smallView);
        f1Extras(card, h);

        // A countdown keeps itself current while it's on screen (and only then)
        if (!h.live && !h.past && h.time > now) {
            ticker = () -> {
                long t = System.currentTimeMillis();
                bigView.setText(h.time > t ? until(h.time, t) : "Starting");
                tick.postDelayed(ticker, 30_000);
            };
            tick.postDelayed(ticker, 30_000);
        }
        if (h.ref != null && !h.ref.isEmpty()) {
            card.setClickable(true);
            card.setOnClickListener(v -> startActivity(DetailActivity.open(this, h)));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(4);
        list.addView(card, lp);
    }

    private TextView badge(String abbr) {
        TextView b = text(abbr, 12, WHITE, true, Gravity.CENTER);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(teamColour(abbr));
        d.setStroke(dp(1), 0x33FFFFFF);
        b.setBackground(d);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        return b;
    }

    /** "2h 14m", "45m", "3d 4h". */
    static String until(long t, long now) {
        long m = Math.max(0, (t - now) / 60_000L);
        if (m >= 24 * 60) return (m / (24 * 60)) + "d " + (m / 60 % 24) + "h";
        if (m >= 60) return (m / 60) + "h " + (m % 60) + "m";
        return m + "m";
    }

    private void mainHeader(String title, int color) {
        TextView h = text(title.toUpperCase(), 14, color, true, Gravity.CENTER);
        h.setPadding(0, dp(14), 0, dp(6));
        list.addView(h);
    }

    private void otherSection(List<Feed.Item> items) {
        boolean any = false;
        for (Feed.Item i : items) {
            if (i.sport != Feed.OTHER) continue;
            any = true;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(12), dp(8), dp(12), dp(9));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(CARD);
            bg.setCornerRadius(dp(14));
            int highlightColor = i.live ? ("TENNIS".equals(i.tag) ? YELLOW : RED) : DIM;
            if (i.live) bg.setStroke(dp(2), highlightColor);
            card.setBackground(bg);

            String statusTag = i.live ? "LIVE" : i.past ? "FT" : "UPCOMING";
            String tag = (i.tag != null ? i.tag + " · " : "") + statusTag + (LiveMode.following(this, i) ? " · FOLLOWING" : "") + (Pin.is(this, i) ? " · ON FACE" : "");
            card.addView(text(tag, 11, i.live ? highlightColor : DIM, true, Gravity.START));
            card.addView(text(i.head, 15, WHITE, true, Gravity.START));
            card.addView(text(i.body, 13, i.live ? YELLOW : DIM, false, Gravity.START));
            // Tap: the match on its own, with its "Live scores" button (v2.2)
            card.setClickable(true);
            card.setOnClickListener(v -> startActivity(DetailActivity.open(this, i)));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(6);
            list.addView(card, lp);
        }
        if (!any) list.addView(text("No other live or recent scores", 13, DIM, false, Gravity.CENTER));
    }

    private void section(String title, int sport, int color, List<Feed.Item> items) {
        TextView h = text(title.toUpperCase(), 13, color, true, Gravity.CENTER);
        h.setPadding(0, dp(10), 0, dp(4));
        list.addView(h);
        boolean any = false;
        for (Feed.Item i : items) {
            if (i.sport != sport) continue;
            any = true;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(12), dp(8), dp(12), dp(9));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(CARD);
            bg.setCornerRadius(dp(14));
            if (i.live) bg.setStroke(dp(2), color);
            card.setBackground(bg);
            String tag = (i.live ? "LIVE" : i.past ? "LAST" : "NEXT") + (LiveMode.following(this, i) ? " · FOLLOWING" : "") + (Pin.is(this, i) ? " · ON FACE" : "");
            card.addView(text(tag, 11, i.live ? color : DIM, true, Gravity.START));
            card.addView(text(i.head, 15, WHITE, true, Gravity.START));
            card.addView(text(i.body, 13, i.live ? YELLOW : DIM, false, Gravity.START));
            if (i != heroItem) f1Extras(card, i);
            if (i.ref != null && !i.ref.isEmpty()) {
                card.setClickable(true);
                card.setOnClickListener(v -> startActivity(DetailActivity.open(this, i)));
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(6);
            list.addView(card, lp);
        }
        if (!any) list.addView(text("Nothing scheduled", 13, DIM, false, Gravity.CENTER));
    }

    private TextView text(String s, int sp, int color, boolean bold, int gravity) {
        return text(this, s, sp, color, bold, gravity);
    }

    static TextView text(android.content.Context c, String s, int sp, int color, boolean bold, int gravity) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setGravity(gravity);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private int dp(float v) {
        return dp(this, v);
    }

    static int dp(android.content.Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }
}
