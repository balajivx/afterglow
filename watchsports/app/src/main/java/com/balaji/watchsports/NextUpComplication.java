package com.balaji.watchsports;

import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;

import androidx.wear.watchface.complications.data.ComplicationData;
import androidx.wear.watchface.complications.data.ComplicationText;
import androidx.wear.watchface.complications.data.CountDownTimeReference;
import androidx.wear.watchface.complications.data.TimeDifferenceComplicationText;
import androidx.wear.watchface.complications.data.TimeDifferenceStyle;
import androidx.wear.watchface.complications.datasource.TimelineEntry;
import androidx.wear.watchface.complications.datasource.TimeInterval;
import androidx.wear.watchface.complications.datasource.ComplicationDataTimeline;
import androidx.wear.watchface.complications.data.ComplicationType;
import androidx.wear.watchface.complications.data.LongTextComplicationData;
import androidx.wear.watchface.complications.data.MonochromaticImage;
import androidx.wear.watchface.complications.data.PlainComplicationText;
import androidx.wear.watchface.complications.data.ShortTextComplicationData;
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService;
import androidx.wear.watchface.complications.datasource.ComplicationRequest;
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The watch-face widget: the one thing that matters now (India live, else whatever's next of India, Arsenal
 * and F1), as long text ("SPORTS · LIV v ARS · Today 22:00") or short ("ARS" / "22:00"). Tapping opens the
 * app. Wear OS asks every 15 minutes, but it only goes online when it matters: India (or anything) live, an
 * event starting within 20 minutes or since started (a Test at stumps: its next day's start), or 3 hours since the last look; otherwise the kept answers
 * are shown again (3 Nov: going online every 15 minutes, ~400 requests a day, drained the watch). When the
 * feeds can't be reached, the last answer is shown again.
 */
public class NextUpComplication extends ComplicationDataSourceService {
    private final ExecutorService net = Executors.newSingleThreadExecutor();

    @Override
    public void onComplicationRequest(ComplicationRequest request, ComplicationRequestListener listener) {
        ComplicationType type = request.getComplicationType();
        android.util.Log.i("WatchSports", "nextup request id=" + request.getComplicationInstanceId() + " " + type
                + " immediate=" + request.isImmediateResponseRequired());
        net.execute(() -> {
            SharedPreferences cache = getSharedPreferences("headline2", MODE_PRIVATE); // "headline" held lines from before India A was dropped
            long now = System.currentTimeMillis();
            SharedPreferences when = getSharedPreferences("fetch", MODE_PRIVATE);
            long next = when.getLong("next", 0);
            boolean due = now - when.getLong("at", 0) > 3 * 3600_000L;
            boolean live = when.getBoolean("live", false);
            boolean near = next > 0 && now > next - 20 * 60_000L;
            // The app has just loaded everything (and asked for this update): its answers are in the cache.
            boolean fresh = now - when.getLong("appAt", 0) < 5 * 60_000L;
            // No network (the watch asleep, or away from the phone): don't try, and don't count it as a check.
            // 27 Nov: Wear OS sometimes asks every 3-5 min (not the 15 in the manifest), and a live match went online
            // every time: near-live scores with Live mode off. Online at most every MIN_GAP; Live mode fetches by itself.
            boolean spaced = now - when.getLong("onlineAt", 0) >= MIN_GAP;
            boolean online = !fresh && spaced && (due || live || near) && hasNetwork();
            // Between the 3-hourly full checks, only the sport that is live or about to start goes online.
            java.util.Set<Integer> only = null;
            if (online && !due) {
                only = new java.util.HashSet<>();
                if (live) only.add(when.getInt("liveSport", Feed.CRICKET));
                if (near) only.add(when.getInt("nextSport", Feed.CRICKET));
            }
            List<Feed.Item> all = online ? Feed.load(getCacheDir(), false, only) : Feed.cached(getCacheDir());
            android.util.Log.i("WatchSports", "nextup online=" + online + " spaced=" + spaced + " live=" + live + " near=" + near + " due=" + due + " fresh=" + fresh);
            // 20 Nov: a check that reached nothing used to count as done, so a Test sat on "STUMPS" for hours
            // after play resumed. Only a check that got an answer counts; a failed one is tried again next time.
            if (online) when.edit().putLong("onlineAt", now).apply();
            boolean reached = online && Feed.lastFetched > 0;
            if (reached) Moments.check(this, all); // a wicket or a result since the last check: buzz (no extra fetches)

            Feed.Item h = Feed.headline(all, now);
            // A match pinned with "Show on watch face" (v2.2, Pin) takes the slot from the usual pick. While it's on
            // (or about to start) the widget fetches its feed at its usual pace (MIN_GAP); with Live scores on too,
            // Live mode's 2-minute fetches mark the cache fresh and the widget stays offline.
            List<Feed.Item> withOther = Feed.cached(getCacheDir(), true);
            if (Pin.due(this, withOther, now) && !fresh && (online || spaced) && hasNetwork()) {
                withOther = Pin.fetch(this);
                when.edit().putLong("onlineAt", now).apply();
                android.util.Log.i("WatchSports", "nextup pin fetched=" + Feed.lastFetched);
            }
            Feed.Item pinned = Pin.current(this, withOther, now);

            if (online || h != null) {
                Feed.Item n = Feed.nextItem(all, now);
                when.edit().putLong("at", reached && only == null ? now : when.getLong("at", 0))
                        .putLong("next", Feed.nextStart(all, now)).putInt("nextSport", n == null ? Feed.CRICKET : n.sport)
                        .putBoolean("live", h != null && liveNow(h, now))
                        .putInt("liveSport", h == null ? Feed.CRICKET : h.sport).apply();
            }
            String[] parts;
            List<String[]> turns = new java.util.ArrayList<>();   // more than one: the face takes turns
            if (pinned != null) {
                parts = parts(pinned, now);
                turns.add(parts);
                // A pinned match that's over keeps its result for up to 2 h (Pin.KEEP_RESULT_MS); meanwhile any other
                // match in play, or starting before that time is up, takes turns with it (the user, 1 Dec 2026).
                if (pinned.past) for (Feed.Item o : Feed.headlines(all, now)) {
                    if (LiveMode.key(o).equals(LiveMode.key(pinned))) continue;
                    long start = Feed.startOf(o);
                    if (Feed.isLive(o, now) || (start > now && start <= Pin.resultUntil(this, now))) turns.add(parts(o, now));
                }
                rail(pinned, now);
                cache.edit().putString("t", String.join("\n", parts)).apply();
            } else if (h != null) {
                List<Feed.Item> shown = Feed.headlines(all, now);
                if (shown.isEmpty()) shown = java.util.Collections.singletonList(h);
                for (Feed.Item t : shown) turns.add(parts(t, now));
                parts = turns.get(0);
                rail(shown.get(0), now);   // the rail follows the soonest
                cache.edit().putString("t", String.join("\n", parts)).apply();
            } else {
                String saved = cache.getString("t", null);
                parts = saved == null ? new String[]{"SPORTS", "No connection", "", "SPT", "--"} : saved.split("\n", -1);
            }
            // 2026-12-05: a line too wide for the face's bar is split into pages that take turns with the rest
            // (the user: "alternate between 2 displays" where it was cut off, e.g. live F1's order).
            if (type == ComplicationType.LONG_TEXT) {
                if (turns.isEmpty()) turns.add(parts);
                List<String[]> paged = new java.util.ArrayList<>();
                for (String[] t : turns) for (String line : faceLines(t, countdownFor(t, now), now)) paged.add(withLine(t, line));
                turns = paged;
                parts = turns.get(0);
            }
            try {
                if (type == ComplicationType.LONG_TEXT) {
                    // 2026-12-05: this face's runtime ignores complication timelines (seen on the watch: it got all
                    // entries and stayed on the first). The face takes turns itself instead, once a minute on its own
                    // redraw: the text on even minutes, the title (which it doesn't otherwise draw) on odd ones. So:
                    // the text = this turn, the title = the next (the same line when there's only one). With more
                    // than two, each answer (every ~15 min) moves on a pair.
                    // The user (5 Dec): a line cut off shows its two halves in turn (every 8 s on the face). That
                    // pair comes first; otherwise two matches share the slot, moving on a pair each answer.
                    for (int k = 0; k + 1 < turns.size(); k++) {
                        if (turns.get(k)[1].equals(turns.get(k + 1)[1]) && turns.get(k)[0].equals(turns.get(k + 1)[0])) {
                            listener.onComplicationData(data(type, turns.get(k), turns.get(k + 1)));
                            return;
                        }
                    }
                    int n = turns.size(), i = n <= 2 ? 0 : (int) ((now / (15 * 60_000L)) % n);
                    listener.onComplicationData(data(type, turns.get(i), turns.get((i + 1) % n)));
                    return;
                }
                ComplicationData first = data(type, parts, null);
                if (turns.size() < 2 || first == null) {
                    listener.onComplicationData(first);
                } else {
                    // Short text (other faces): alternate every TURN seconds for the next half hour, for faces that
                    // follow timelines (no wake-ups, nothing fetched); each countdown keeps ticking on its own.
                    List<ComplicationData> each = new java.util.ArrayList<>();
                    for (String[] t : turns) each.add(data(type, t, null));
                    List<TimelineEntry> entries = new java.util.ArrayList<>();
                    java.time.Instant t0 = java.time.Instant.ofEpochMilli(now - now % (TURN * 1000L));
                    for (int k = 1; k < TURNS; k++) {
                        java.time.Instant a = t0.plusSeconds((long) k * TURN), b = a.plusSeconds(TURN);
                        entries.add(new TimelineEntry(new TimeInterval(a, b), each.get(k % each.size())));
                    }
                    listener.onComplicationDataTimeline(new ComplicationDataTimeline(first, entries));
                }
            } catch (Exception ignored) {
            }
        });
    }

    /** The widget's own fetches are at least this far apart (Live mode and the app fetch on their own). */
    static final long MIN_GAP = 12 * 60_000L;

    /** Short text timelines: seconds each event stays on, and how many turns (half an hour). */
    static final int TURN = 60, TURNS = 30;

    /** {label, head, body, shortTitle, shortText, start, day, track} for one event. */
    private static String[] parts(Feed.Item h, long now) {
        // The last part: when it starts, for a countdown the watch keeps ticking by itself (0: none).
        long start = h.past ? 0 : h.live ? h.resume : h.time;
        // At stumps, which day's play is next ("Day 2"): resume = first day's start + N days - 30 min.
        String day = h.live && h.resume > 0 ? String.valueOf((h.resume - h.time + 30 * 60_000L) / (24 * 3600_000L) + 1) : "";
        // Race week: the circuit's own outline stands in for the flag (a track drawing per circuit).
        String track = h.sport == Feed.F1 && h.circuit != null && !h.past && start - now < 7 * 24 * 3600_000L ? h.circuit : "";
        if (h.live && h.resume > 0 && now >= h.resume) start = 0; // play is due: no countdown (see label)
        if (h.sport == Feed.OTHER) {
            // A followed match from other scores: a short title by its feed, and the face line made in faceLine0.
            String code = "FOOTBALL".equals(h.tag) ? "FTB" : "TENNIS".equals(h.tag) ? "TEN" : "CRK";
            String score = h.body == null ? "" : h.body.split("  ·  ")[0];
            return new String[]{label(h, now), h.head, h.body == null ? "" : h.body, code,
                    h.live ? (score.length() <= 7 && !score.isEmpty() ? score : "LIVE") : h.past ? "FT" : Feed.clock(h.time),
                    String.valueOf(start), day, track};
        }
        return new String[]{label(h, now), h.head, h.body, h.shortTitle, h.shortText, String.valueOf(start), day, track};
    }

    @Override
    public ComplicationData getPreviewData(ComplicationType type) {
        return data(type, new String[]{"ARSENAL", "Arsenal v Hull City", "Today 20:30  ·  Premier League", "ARS", "20:30"}, null);
    }

    /**
     * A live match the widget should check every 15 minutes: in play, or a Test at stumps once the next day's
     * start is near or past (until the feed says it's under way, or stumps keeps being reported).
     * Works for all sports (cricket, football, F1).
     */
    static boolean liveNow(Feed.Item h, long now) {
        return Feed.isLive(h, now);
    }

    private boolean hasNetwork() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            return cm == null || cm.getActiveNetwork() != null;
        } catch (Exception e) {
            return true;
        }
    }

    /**
     * "LIVE"; "STUMPS" until the next day's start; "PLAY" once it's due but the feed hasn't been reached since
     * (the last score, "Day 2 on"); else the sport ("CRICKET", "ARSENAL", "F1") for what's next or just finished.
     */
    static String label(Feed.Item h, long now) {
        if (h.live) return h.resume == 0 ? "LIVE" : now < h.resume ? "STUMPS" : "PLAY";
        if (h.sport == Feed.OTHER) return h.tag == null ? "SPORTS" : h.tag;
        return h.sport == Feed.CRICKET ? "CRICKET" : h.sport == Feed.FOOTBALL ? "ARSENAL" : "F1";
    }

    /**
     * {label, head, body, shortTitle, shortText} as the type asked for. Long text: [next] (the face's other
     * minute) goes in the title; without one, the title repeats the line.
     */
    private ComplicationData data(ComplicationType type, String[] p, String[] next) {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE);
        PlainComplicationText desc = text(p[1] + ", " + p[2]);
        long start = p.length > 5 ? parseLong(p[5]) : 0;
        long now = System.currentTimeMillis();
        boolean countdown = countdownFor(p, now);
        if (type == ComplicationType.SHORT_TEXT) {
            ComplicationText t = countdown ? countdown(start, null, false) : text(p[4]);
            return new ShortTextComplicationData.Builder(t, desc).setTitle(text(p[3])).setTapAction(open)
                    .setMonochromaticImage(icon(p)).build();
        }
        if (type == ComplicationType.LONG_TEXT) {
            String line = p.length > 8 && !p[8].isEmpty() ? p[8] : faceLine(p, countdown, now);
            // Stumps: whole hours ("Day 3 in 16h") leave room for both scores; minutes in the last hour.
            ComplicationText t = line.contains("^1") ? countdown(start, line, "STUMPS".equals(p[0])) : text(line);
            ComplicationText other = t;
            if (next != null && next != p) {
                long s2 = next.length > 5 ? parseLong(next[5]) : 0;
                String l2 = next.length > 8 && !next[8].isEmpty() ? next[8] : faceLine(next, countdownFor(next, now), now);
                other = l2.contains("^1") ? countdown(s2, l2, "STUMPS".equals(next[0])) : text(l2);
            }
            // The face's odd minute draws the small image as the second line's sport icon.
            String[] second = next != null ? next : p;
            return new LongTextComplicationData.Builder(t, desc).setTitle(other).setTapAction(open)
                    .setMonochromaticImage(icon(p))
                    .setSmallImage(new androidx.wear.watchface.complications.data.SmallImage.Builder(iconRes(second),
                            androidx.wear.watchface.complications.data.SmallImageType.ICON).build()).build();
        }
        return null;
    }

    /**
     * The face's one line, for {label, head, body, shortTitle, shortText, start, day}: the sport's icon sits in
     * front of it, so the line needn't name the sport, and ~245 px at 17 px bold must hold it (in the face's
     * font: about 31 characters). "^1" marks a countdown the watch keeps current itself.
     *   live cricket  "LIVE · NZ 243/5 · IND 40/3"       stumps   "NZ 243/5 · Day 2 in ^1"
     *   Arsenal soon  "Newcastle vs ARS · in ^1"          F1 soon  "Las Vegas · FP1 in ^1"
     *   this week     "Newcastle vs ARS · Sat 23:00"      later    "Newcastle vs ARS · 5 Dec 23:00"
     *   results       "Newcastle 1–2 ARS · Won"           F1       "Brazilian · LEC P8 · HAM P9"
     */
    static String faceLine(String[] p, boolean countdown, long now) {
        return faceLine0(p, countdown, now).replace("  ·  ", " · ");
    }

    /** Whether the line counts down (a start within a day; further off, the day and time read better). */
    static boolean countdownFor(String[] p, long now) {
        long start = p.length > 5 ? parseLong(p[5]) : 0;
        return start > now && start - now < 24 * 3600_000L;
    }

    /** [p] with its face line fixed to [line] (slot 8), so one event can show as two pages. */
    private static String[] withLine(String[] p, String line) {
        String[] q = java.util.Arrays.copyOf(p, Math.max(p.length, 9));
        for (int i = 0; i < q.length; i++) if (q[i] == null) q[i] = "";
        q[8] = line;
        return q;
    }

    /**
     * The face line as one page when it fits, else two (or more) pages that each fit; the face takes turns.
     *   live F1  "Abu Dhabi · FP3 · RUS leads"  then  "FP3 · LEC P6 · HAM P7"
     *   other    the first part (who / what) stays on every page, the rest shared out in order.
     */
    static List<String> faceLines(String[] p, boolean countdown, long now) {
        List<String> pages = new java.util.ArrayList<>();
        if ("F1".equals(p[3]) && "LIVE".equals(p[0]) && p[2] != null && p[2].contains(" leads")) {
            // ESPN's running order: "FP3  ·  RUS leads  ·  LEC P6 HAM P7" (race: "Lap 23  ·  ...").
            String[] b = p[2].split("\\s+·\\s+");
            String session = b[0], leads = "", ferrari = "";
            for (String s : b) {
                if (s.endsWith(" leads")) leads = s;
                else if (s.matches("([A-Z]{3} P\\d+ ?)+")) ferrari = s.trim().replace(" P", "\u0000").replace(" ", " · ").replace("\u0000", " P");
            }
            String race = shortRace(p[1]);
            String one = race + " · " + session + (leads.isEmpty() ? "" : " · " + leads);
            String all = ferrari.isEmpty() ? one : one + " · " + ferrari;
            if (fits(all)) return java.util.Collections.singletonList(all);
            pages.add(fits(one) ? one : session + (leads.isEmpty() ? "" : " · " + leads));
            if (!ferrari.isEmpty()) pages.add(session + " · " + ferrari);
            return pages;
        }
        String line = faceLine(p, countdown, now);
        if (fitsShown(line)) return java.util.Collections.singletonList(line);
        String[] bits = line.split(" · ");
        if (bits.length < 2) return java.util.Collections.singletonList(line); // nothing to share out
        if (bits.length == 2) return java.util.Arrays.asList(bits[0], bits[1]); // who, then when / the score
        // The first part (who / what) leads every page while it leaves room; when it's that wide on its own,
        // it gets a page to itself and the rest are packed after it.
        boolean lead = fitsShown(bits[0] + " · " + bits[1]);
        String anchor = lead ? bits[0] : "", page = anchor;
        if (!lead) pages.add(bits[0]);
        for (int i = 1; i < bits.length; i++) {
            String more = page.isEmpty() ? bits[i] : page + " · " + bits[i];
            if (!page.equals(anchor) && !fitsShown(more)) {
                pages.add(page);
                more = anchor.isEmpty() ? bits[i] : anchor + " · " + bits[i];
            }
            page = more;
        }
        pages.add(page);
        return pages;
    }

    /** fits() with a countdown at its widest ("16h 59m"). */
    private static boolean fitsShown(String line) {
        return fits(line.replace("^1", "16h 59m"));
    }

    private static String faceLine0(String[] p, boolean countdown, long now) {
        if ("FTB".equals(p[3]) || "TEN".equals(p[3])) return otherLine(p);
        boolean arsenal = p[1].contains("Arsenal"), f1 = "F1".equals(p[3]);
        long start = p.length > 5 ? parseLong(p[5]) : 0;
        String head = p[1].replace("Arsenal", "ARS");
        // 2026-11-23: club names pushed the kick-off time off the face: both sides as 3-letter codes ("NEW vs ARS").
        if (arsenal) head = teamCodes(p[1]);
        if (f1) head = shortRace(head);
        // 2026-12-05: live F1 went through the cricket score code (no race name, too wide); faceLines() pages it.
        if (f1 && "LIVE".equals(p[0]) && p[2] != null && p[2].contains(" leads")) {
            List<String> pages = faceLines(p, countdown, now);
            return pages.get(0);
        }
        boolean scored = p[2].matches(".*\\d.*") && !arsenal;
        if ("STUMPS".equals(p[0]) && scored) {
            // 2026-11-30: the side batting first, its innings now and what it needs ("IND 115/1 · need 303").
            String core = cricketLine(p[2], false);
            String day = p.length > 6 && !p[6].isEmpty() ? "Day " + p[6] : "Play";
            String line = core + " · " + day + " in ^1";
            if (countdown && fits(line.replace("^1", "16h"))) return line;
            return fits(core + " · Stumps") ? core + " · Stumps" : core;
        }
        if ("PLAY".equals(p[0]) && scored) {
            // Play is due again; the score is the last one we had until the feed is reached.
            String core = cricketLine(p[2], false);
            String on = core + " · " + (p.length > 6 && !p[6].isEmpty() ? "Day " + p[6] + " on" : "play on");
            return fits(on) ? on : core;
        }
        if ("LIVE".equals(p[0]) && scored) return cricketLine(p[2], true);
        if ("LIVE".equals(p[0])) return head + "  ·  LIVE";
        if (f1 && p[2].startsWith("Podium")) {
            // The last race: where the Ferraris finished ("Brazilian · LEC P8 · HAM P9"), else the winner.
            int fe = p[2].indexOf("Ferrari ");
            String ferrari = fe < 0 ? "P1 " + p[2].substring(7).split(" ")[0] : p[2].substring(fe + 8).replace(", ", "  ·  ");
            return head + "  ·  " + ferrari;
        }
        if (start == 0 && arsenal) return head + "  ·  " + p[2].split("  ·  ")[0]; // "Won": the day isn't needed
        String session = f1 && p[2].contains("  ·  ") ? p[2].substring(p[2].lastIndexOf("  ·  ") + 5) : "";
        session = session.replace("Sprint Shootout", "Sprint Q").replace("Qualifying", "Quali");
        if (countdown) return head + "  ·  " + (session.isEmpty() ? "" : session + " ") + "in ^1";
        // "Sat 21 Nov 23:00": this week the day says it ("Sat 23:00"); further off, the date ("21 Nov 23:00").
        String when = p[2].replace("Today ", "").replace("Tomorrow ", "Tmrw ").replaceAll("  ·  Premier League$", "");
        when = start > 0 && start - now < 6 * 24 * 3600_000L
                ? when.replaceAll("^([A-Z][a-z]{2}) \\d{1,2} [A-Z][a-z]{2} ", "$1 ")
                : when.replaceAll("^[A-Z][a-z]{2} (\\d{1,2} [A-Z][a-z]{2}) ", "$1 ");
        if (f1) when = when.replace("Qualifying", "Quali").replace("Sprint Shootout", "Sprint Q");
        return when.isEmpty() ? head : head + "  ·  " + when;
    }

    /**
     * Live cricket for the face (2026-11-30: the old "both sides, every innings" line was cut off): the side
     * batting now first, its current innings only, then the one thing that matters:
     *   chasing, limited overs  "IND 120/3 · need 45 off 30"     chasing, Test  "IND 115/1 · need 303"
     *   Test, behind or ahead   "IND 120/3 · trail by 236"       "NZ 307/5 · lead by 417"
     *   first innings           "IND 182/3 · 31 ov"              innings break  "NZ 307/5d · IND 246"
     * From ESPN's scores as the feed keeps them: "NZ 356 & 307/5d  ·  IND 246 & 115/1 (52 ov, target 418)".
     */
    static String cricketLine(String body, boolean withOvers) {
        String[] sides = body.split("\\s+·\\s+");
        String[] code = new String[sides.length], inns = new String[sides.length];
        int bat = -1;
        for (int i = 0; i < sides.length; i++) {
            String s = sides[i].trim();
            int sp = s.indexOf(' ');
            if (sp < 0) return body.replaceAll("\\s*\\([^)]*\\)", "").replace("  ·  ", " · ");
            code[i] = s.substring(0, sp);
            inns[i] = s.substring(sp + 1).trim();
            // Overs in brackets: the side batting now (the chasing side if ever both have them).
            if (inns[i].contains("(") && (bat < 0 || inns[i].contains("target"))) bat = i;
        }
        if (sides.length > 2 || bat < 0) {
            // Between innings (or one side only): each side's latest innings.
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < sides.length; i++) {
                if (code[i] == null) continue;
                String[] parts = inns[i].replaceAll("\\s*\\([^)]*\\)", "").split("\\s*&\\s*");
                b.append(b.length() > 0 ? " · " : "").append(code[i]).append(' ').append(parts[parts.length - 1]);
            }
            return b.toString();
        }
        int other = sides.length == 2 ? 1 - bat : -1;
        String mine = inns[bat];
        String bracket = mine.substring(mine.indexOf('(') + 1).replaceAll("\\).*", "");
        String[] myInns = mine.replaceAll("\\s*\\([^)]*\\)", "").split("\\s*&\\s*");
        String now = myInns[myInns.length - 1];
        String head = code[bat] + " " + now;
        java.util.regex.Matcher t = java.util.regex.Pattern.compile("target (\\d+)").matcher(bracket);
        java.util.regex.Matcher ov = java.util.regex.Pattern.compile("([\\d.]+)(?:/(\\d+))? ov").matcher(bracket);
        boolean overs = ov.find();
        if (t.find()) {
            int need = Integer.parseInt(t.group(1)) - runs(now);
            if (need <= 0) return head;
            if (overs && ov.group(2) != null) {
                String[] o = ov.group(1).split("\\.");
                int left = Integer.parseInt(ov.group(2)) * 6 - Integer.parseInt(o[0]) * 6 - (o.length > 1 ? Integer.parseInt(o[1]) : 0);
                if (left > 0) return head + " · need " + need + " off " + left;
            }
            return head + " · need " + need;
        }
        if (other >= 0 && inns[other].matches("\\d.*")) {
            int lead = 0;
            for (String i : myInns) lead += runs(i);
            for (String i : inns[other].replaceAll("\\s*\\([^)]*\\)", "").split("\\s*&\\s*")) lead -= runs(i);
            return head + (lead > 0 ? " · lead by " + lead : lead < 0 ? " · trail by " + -lead : " · level");
        }
        return overs && withOvers ? head + " · " + ov.group(1) + " ov" : head;
    }

    private static int runs(String innings) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\d+)").matcher(innings.trim());
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** Barlow SemiBold at the face's 23 px, tenths of a pixel for ' '..'~' (from the font file). */
    private static final int[] W = {50,60,70,140,100,180,130,40,60,60,80,100,50,70,50,90,100,60,100,100,110,100,100,90,100,100,60,50,100,100,100,100,170,100,110,110,110,100,100,110,110,50,100,110,100,120,120,110,110,100,110,100,100,110,110,150,110,100,90,80,90,80,100,90,50,100,100,100,100,100,70,100,100,50,50,100,50,150,100,100,100,100,70,90,60,100,100,140,100,90,80,70,40,70,110};

    /** Whether a line fits the face's sports bar (248 px after the icon; 2 px kept spare). */
    static boolean fits(String line) {
        int w = 0;
        for (char c : line.toCharArray()) w += c >= 32 && c <= 126 ? W[c - 32] : c == '·' ? 50 : 100;
        return w <= 2460;
    }

    /**
     * A followed football or tennis match (other scores): "RMA 2–1 BAR · 67'", "RMA 2–1 BAR · FT",
     * "SIN v ALC · LIVE" (tennis sets don't fit beside the names; the app shows them).
     */
    static String otherLine(String[] p) {
        String[] side = p[1].split(" v ", 2);
        String a = side.length == 2 ? teamCode(lastWord(side[0], p[3])) : p[1];
        String b = side.length == 2 ? teamCode(lastWord(side[1], p[3])) : "";
        String[] body = p[2].split("  ·  ");
        if ("FTB".equals(p[3]) && body.length > 0 && body[0].matches("\\d+\\s*[–-]\\s*\\d+")) {
            String score = body[0].replace(" ", "").replace("-", "–");
            String when = "LIVE".equals(p[0]) ? (body.length > 1 ? body[1] : "LIVE") : "FT";
            return a + " " + score + " " + b + "  ·  " + when;
        }
        String mid = b.isEmpty() ? a : a + " v " + b;
        return mid + "  ·  " + ("LIVE".equals(p[0]) ? "LIVE" : p[4]);
    }

    /** Tennis players go by surname ("Jannik Sinner" -> "Sinner"); football teams as they are. */
    private static String lastWord(String name, String code) {
        if (!"TEN".equals(code)) return name.trim();
        String[] w = name.trim().split("\\s+");
        return w[w.length - 1];
    }

    /** "Saudi Arabian GP" -> "Saudi": the flag says it's F1, and the race's name has to share the line. */
    static String shortRace(String s) {
        return s.replace(" GP", "").replace("Saudi Arabian", "Saudi").replace("Emilia Romagna", "Imola")
                .replace("United States", "USA").replace("Mexico City", "Mexico").replace("São Paulo", "Brazil")
                .replace("Sao Paulo", "Brazil");
    }

    /** "Newcastle United v Arsenal" -> "NEW vs ARS", "Newcastle United 1–2 Arsenal" -> "NEW 1–2 ARS". */
    static String teamCodes(String head) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(.+?) (v|\\d+\\s*[–-]\\s*\\d+) (.+)$").matcher(head.trim());
        if (!m.matches()) return head.replace("Arsenal", "ARS");
        String mid = m.group(2).equals("v") ? "vs" : m.group(2).replace("-", "–").replace(" ", "");
        return teamCode(m.group(1)) + " " + mid + " " + teamCode(m.group(3));
    }

    private static final java.util.Map<String, String> CODES = new java.util.HashMap<>();
    static {
        String[] pairs = {
            // Premier League (and recent members)
            "Arsenal=ARS", "Aston Villa=AVL", "Bournemouth=BOU", "AFC Bournemouth=BOU", "Brentford=BRE", "Brighton & Hove Albion=BHA",
            "Brighton=BHA", "Burnley=BUR", "Chelsea=CHE", "Crystal Palace=CRY", "Everton=EVE", "Fulham=FUL", "Leeds United=LEE",
            "Liverpool=LIV", "Manchester City=MCI", "Manchester United=MUN", "Newcastle United=NEW", "Nottingham Forest=NFO",
            "Sunderland=SUN", "Tottenham Hotspur=TOT", "West Ham United=WHU", "Wolverhampton Wanderers=WOL", "Wolves=WOL",
            "Leicester City=LEI", "Southampton=SOU", "Ipswich Town=IPS", "Hull City=HUL", "Coventry City=COV", "Sheffield United=SHU",
            "Luton Town=LUT", "Watford=WAT", "Norwich City=NOR", "Middlesbrough=MID", "Stoke City=STK", "West Bromwich Albion=WBA",
            // Europe
            "Borussia Dortmund=BVB", "Bayern Munich=BAY", "FC Bayern München=BAY", "Bayer Leverkusen=LEV", "RB Leipzig=RBL",
            "Eintracht Frankfurt=SGE", "VfB Stuttgart=VFB", "Real Madrid=RMA", "Barcelona=BAR", "FC Barcelona=BAR",
            "Atlético Madrid=ATM", "Atletico Madrid=ATM", "Athletic Club=ATH", "Villarreal=VIL", "Real Sociedad=RSO", "Sevilla=SEV",
            "Paris Saint-Germain=PSG", "Marseille=OM", "Olympique de Marseille=OM", "Monaco=MON", "AS Monaco=MON", "Lille=LIL", "Lyon=OL",
            "Inter Milan=INT", "Internazionale=INT", "Inter=INT", "AC Milan=MIL", "Juventus=JUV", "Napoli=NAP", "Atalanta=ATA",
            "Roma=ROM", "AS Roma=ROM", "Lazio=LAZ", "Benfica=BEN", "FC Porto=POR", "Porto=POR", "Sporting CP=SCP", "Sporting Lisbon=SCP",
            "Ajax=AJA", "PSV Eindhoven=PSV", "PSV=PSV", "Feyenoord=FEY", "Club Brugge=BRU", "Union St.-Gilloise=USG", "Galatasaray=GAL",
            "Fenerbahce=FEN", "Celtic=CEL", "Rangers=RAN", "Olympiacos=OLY", "Slavia Prague=SLA", "Bodo/Glimt=BOD", "Bodø/Glimt=BOD",
            "FC Copenhagen=FCK", "Copenhagen=FCK", "Qarabag=QAR", "Kairat Almaty=KAI", "Pafos=PAF", "Shakhtar Donetsk=SHA",
            "Red Bull Salzburg=SAL", "Young Boys=YB", "Dinamo Zagreb=DZG", "Sparta Prague=SPA", "Sturm Graz=STU"};
        for (String p : pairs) { int e = p.indexOf('='); CODES.put(p.substring(0, e), p.substring(e + 1)); }
    }

    /** A club's 3-letter code; unknown: the first 3 letters of its main word ("Hellas Verona" -> "VER"). */
    static String teamCode(String name) {
        String n = name.trim();
        String c = CODES.get(n);
        if (c != null) return c;
        String core = n.replaceAll("\\b(FC|AFC|CF|SC|AC|AS|SS|SSC|SL|CD|RC|UD|SD|Club|Real|Borussia|Olympique|Sporting|Hellas|VfL|TSG|1\\.)\\b", " ")
                .replaceAll("\\b(United|City|Town|Hotspur|Wanderers|Albion|Athletic|Rovers)\\b", " ").trim();
        if (core.isEmpty()) core = n;
        String word = core.split("\\s+")[0].replaceAll("[^\\p{L}]", "");
        if (word.length() < 3) word = core.replaceAll("[^\\p{L}]", "");
        return word.length() >= 3 ? word.substring(0, 3).toUpperCase(java.util.Locale.ROOT) : n.toUpperCase(java.util.Locale.ROOT);
    }

    /** "Newcastle United" -> "Newcastle", "Brighton & Hove Albion" -> "Brighton": room for the time. */
    static String shortTeams(String s) {
        return s.replace("Brighton & Hove Albion", "Brighton").replace("Wolverhampton Wanderers", "Wolves")
                .replace("Hull City", "Hull").replace("Tottenham Hotspur", "Spurs")
                .replace("Nottingham Forest", "Forest")
                .replaceAll(" (United|City|Albion|Wanderers|Hotspur|FC)\\b", "");
    }

    /**
     * The sport's icon (white; the face tints it): from the short title, "F1", "ARS" or a cricket side; in race
     * week, the Grand Prix's circuit (ic_track_<circuitId>) when it's one we have.
     */
    private MonochromaticImage icon(String[] p) {
        return new MonochromaticImage.Builder(iconRes(p)).build();
    }

    private android.graphics.drawable.Icon iconRes(String[] p) {
        String shortTitle = p[3];
        int res = "F1".equals(shortTitle) ? R.drawable.ic_f1
                : "ARS".equals(shortTitle) || "FTB".equals(shortTitle) ? R.drawable.ic_football
                : "TEN".equals(shortTitle) ? R.drawable.ic_tennis : R.drawable.ic_cricket;
        int track = trackIcon(this, p.length > 7 ? p[7] : "", "ic_track_");
        if (track != 0) res = track;
        return android.graphics.drawable.Icon.createWithResource(this, res);
    }

    /** The drawable "<prefix><circuitId>" (ic_track_vegas, track_vegas), or 0 when there's none. */
    static int trackIcon(android.content.Context c, String circuit, String prefix) {
        if (circuit == null || circuit.isEmpty() || !circuit.matches("[a-z_]+")) return 0;
        return c.getResources().getIdentifier(prefix + circuit, "drawable", c.getPackageName());
    }

    /**
     * What the face's rail under the pill shows (RailComplication reads it; no going online): how close the next
     * start is, a live match, or a Test's days. It's asked to redraw only when that changes.
     */
    private void rail(Feed.Item h, long now) {
        boolean test = h.sport == Feed.CRICKET && h.end - h.time > 24 * 3600_000L;
        long start = h.live || h.past ? 0 : h.time;
        int day = h.live && test ? Math.max(1, Math.min(5, h.day > 0 ? h.day : 1)) : 0;
        SharedPreferences r = getSharedPreferences("rail", MODE_PRIVATE);
        if (r.getLong("start", -1) == start && r.getBoolean("live", false) == h.live && r.getInt("day", -1) == day) return;
        r.edit().putLong("start", start).putBoolean("live", h.live).putInt("day", day).apply();
        ComplicationDataSourceUpdateRequester.create(this, new android.content.ComponentName(this, RailComplication.class)).requestUpdateAll();
    }

    /** "2h 14m" (or [template] with ^1 in its place) to [start], kept current by the watch itself. */
    private static ComplicationText countdown(long start, String template, boolean wholeUnits) {
        TimeDifferenceComplicationText.Builder b = new TimeDifferenceComplicationText.Builder(
                wholeUnits ? TimeDifferenceStyle.SHORT_SINGLE_UNIT : TimeDifferenceStyle.SHORT_DUAL_UNIT, new CountDownTimeReference(java.time.Instant.ofEpochMilli(start)))
                .setMinimumTimeUnit(java.util.concurrent.TimeUnit.MINUTES);
        if (template != null) b.setText(template);
        return b.build();
    }

    private static long parseLong(String s) {
        try {
            return Long.parseLong(s);
        } catch (Exception e) {
            return 0;
        }
    }

    private static PlainComplicationText text(String s) {
        return new PlainComplicationText.Builder(s).build();
    }

    @Override
    public void onDestroy() {
        net.shutdownNow();
        super.onDestroy();
    }
}
