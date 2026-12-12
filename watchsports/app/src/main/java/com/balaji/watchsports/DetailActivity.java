package com.balaji.watchsports;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * One match in full, opened by tapping its card (see Details for what each sport shows). Fetched when opened;
 * a live match reloads every minute while it's on screen, and nothing runs once it's left.
 */
public class DetailActivity extends Activity {
    static final String SPORT = "sport", REF = "ref", HEAD = "head", TAG = "tag", LIVE = "live", PAST = "past",
            TIME = "time", FEED = "feed", COMP = "comp", BODY = "body";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable reload = this::load;
    private LinearLayout list;
    private ScrollView scroll;
    private int sport, color;
    private String ref;
    private boolean live;
    /** The match as it was when opened: what "Live scores" follows (LiveMode.key). */
    private Feed.Item item;

    static Intent open(Activity from, Feed.Item i) {
        return new Intent(from, DetailActivity.class).putExtra(SPORT, i.sport).putExtra(REF, i.ref).putExtra(HEAD, i.head)
                .putExtra(TAG, i.live ? "LIVE" : i.past ? "LAST" : "NEXT").putExtra(LIVE, i.live).putExtra(PAST, i.past)
                .putExtra(TIME, i.time).putExtra(FEED, i.tag).putExtra(COMP, i.competition).putExtra(BODY, i.body);
    }

    /** Other scores have no details page of their own: their score line is all there is. */
    private boolean hasDetails() {
        return sport != Feed.OTHER && ref != null && !ref.isEmpty();
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent in = getIntent();
        sport = in.getIntExtra(SPORT, Feed.CRICKET);
        ref = in.getStringExtra(REF);
        live = in.getBooleanExtra(LIVE, false);
        item = new Feed.Item();
        item.sport = sport;
        item.ref = ref;
        item.head = in.getStringExtra(HEAD);
        item.live = live;
        item.past = in.getBooleanExtra(PAST, false);
        item.time = in.getLongExtra(TIME, 0);
        item.tag = in.getStringExtra(FEED);
        item.competition = in.getStringExtra(COMP);
        item.body = in.getStringExtra(BODY);
        color = sport == Feed.F1 ? MainActivity.YELLOW : MainActivity.RED;
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF000000);
        scroll.setVerticalScrollBarEnabled(false);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        int side = MainActivity.dp(this, 26);
        list.setPadding(side, MainActivity.dp(this, 34), side, MainActivity.dp(this, 52));
        scroll.addView(list);
        setContentView(scroll);
        header();
        list.addView(MainActivity.text(this, "Loading…", 14, MainActivity.DIM, false, Gravity.CENTER));
    }

    @Override
    public boolean dispatchGenericMotionEvent(android.view.MotionEvent e) {
        return MainActivity.crown(this, scroll, e) || super.dispatchGenericMotionEvent(e);
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    @Override
    protected void onPause() {
        super.onPause();
        main.removeCallbacks(reload);
    }

    private void header() {
        Intent in = getIntent();
        list.addView(MainActivity.text(this, in.getStringExtra(TAG), 11, live ? color : MainActivity.DIM, true, Gravity.CENTER));
        list.addView(MainActivity.text(this, in.getStringExtra(HEAD), 16, MainActivity.WHITE, true, Gravity.CENTER));
        if (!hasDetails() && item.body != null && !item.body.isEmpty())
            list.addView(MainActivity.text(this, item.body, 13, live ? MainActivity.YELLOW : MainActivity.DIM, false, Gravity.CENTER));
        if (!item.past) liveControls();
        else if (Pin.is(this, item)) faceSwitch(false);   // finished but still on the face: let it be taken off (1 Dec)
    }

    /**
     * "Live scores" for this match: one tap follows it (Live mode, every 2 min, only this match), another stops.
     * "Show on watch face" (Pin), on its own, puts it in the face's slot at the usual ~15 min pace; with Live
     * scores on as well it updates every 2 min. Finished matches have nothing to follow.
     */
    private void liveControls() {
        boolean on = LiveMode.following(this, item);
        TextView b = MainActivity.text(this, on ? "●  Live scores ON" : "Live scores OFF", 14,
                on ? 0xFF000000 : MainActivity.WHITE, true, Gravity.CENTER);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setCornerRadius(MainActivity.dp(this, 20));
        if (on) bg.setColor(color);
        else bg.setStroke(MainActivity.dp(this, 2), color);
        b.setBackground(bg);
        int v = MainActivity.dp(this, 9);
        b.setPadding(v, v, v, v);
        b.setClickable(true);
        b.setOnClickListener(x -> {
            if (LiveMode.following(this, item)) {
                LiveMode.unfollow(this, item);
                android.widget.Toast.makeText(this, "Live scores off", android.widget.Toast.LENGTH_SHORT).show();
            } else {
                boolean other = LiveMode.on(this);   // Live mode was on for something else: this replaces it
                LiveMode.follow(this, item);
                android.widget.Toast.makeText(this, (other ? "Now following " : "Following ") + item.head
                        + (item.live ? " · every 2 min" : " · from the start"), android.widget.Toast.LENGTH_SHORT).show();
            }
            refreshHeader();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = MainActivity.dp(this, 8);
        list.addView(b, lp);
        faceSwitch(on);
    }

    /**
     * "Show on watch face" (Pin). Shown for every match not yet over, and for a finished one while it's still on
     * the face (it would otherwise stay until it unpins itself 2 h after the result).
     */
    private void faceSwitch(boolean liveOn) {
        boolean on = liveOn;
        // On the face: separate from Live scores, so a match can sit on the face at the usual ~15 min pace.
        android.widget.Switch face = new android.widget.Switch(this);
        face.setText("Show on watch face");
        face.setTextColor(MainActivity.WHITE);
        face.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13);
        face.setChecked(Pin.is(this, item));
        face.setOnCheckedChangeListener((x, show) -> {
            if (show) Pin.set(this, item);
            else if (Pin.is(this, item)) Pin.clear(this);
            refreshHeader();
        });
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-1, -2);
        fp.topMargin = MainActivity.dp(this, 6);
        list.addView(face, fp);
        String note = item.past ? (Pin.is(this, item) ? "Match over · the result stays on the face for 2 h, or switch it off now" : "Off the face")
                : !Pin.is(this, item) ? "In the face's sports slot instead of the usual pick, until the match ends."
                : on ? "On the face · updates every 2 min (Live scores on)"
                : "On the face · updates about every 15 min. Turn Live scores on for every 2 min.";
        list.addView(MainActivity.text(this, note, 11, MainActivity.DIM, false, Gravity.CENTER));
    }

    /** Redraws the header and its controls in place (the details below stay). */
    private void refreshHeader() {
        if (!hasDetails()) show(java.util.Collections.emptyList());
        else if (last != null) show(last);
        else {
            list.removeAllViews();
            header();
            list.addView(MainActivity.text(this, "Loading…", 14, MainActivity.DIM, false, Gravity.CENTER));
        }
    }

    private List<Details.Line> last;

    private void load() {
        main.removeCallbacks(reload);
        if (!hasDetails()) {
            show(java.util.Collections.emptyList());
            return;
        }
        new Thread(() -> {
            List<Details.Line> lines;
            try {
                lines = Details.load(sport, ref);
            } catch (Exception e) {
                lines = null;
            }
            List<Details.Line> got = lines;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                show(got);
                if (live) main.postDelayed(reload, 60_000);
            });
        }).start();
    }

    private void show(List<Details.Line> lines) {
        if (lines != null && hasDetails()) last = lines;
        list.removeAllViews();
        header();
        if (lines == null) {
            list.addView(MainActivity.text(this, "Couldn't load the details. Is the phone or Wi-Fi connected?", 13,
                    MainActivity.DIM, false, Gravity.CENTER));
            return;
        }
        for (Details.Line l : lines) {
            switch (l.style) {
                case Details.HEAD: {
                    TextView h = MainActivity.text(this, l.left.toUpperCase(), 11, color, true, Gravity.START);
                    h.setPadding(0, MainActivity.dp(this, 10), 0, MainActivity.dp(this, 2));
                    list.addView(h);
                    break;
                }
                case Details.ROW: {
                    LinearLayout row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    TextView a = MainActivity.text(this, l.left, 13, MainActivity.WHITE, false, Gravity.START);
                    TextView b = MainActivity.text(this, l.right, 13, live ? MainActivity.YELLOW : MainActivity.WHITE, true, Gravity.END);
                    row.addView(a, new LinearLayout.LayoutParams(0, -2, 1));
                    row.addView(b, new LinearLayout.LayoutParams(-2, -2));
                    row.setPadding(0, MainActivity.dp(this, 1), 0, MainActivity.dp(this, 1));
                    list.addView(row);
                    break;
                }
                case Details.NOTE:
                    list.addView(MainActivity.text(this, l.left, 13, MainActivity.YELLOW, true, Gravity.CENTER));
                    break;
                default:
                    list.addView(MainActivity.text(this, l.left, 12, MainActivity.DIM, false, Gravity.CENTER));
            }
        }
    }
}
