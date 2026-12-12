# Sports: India cricket, Arsenal and Formula 1 on the user's OnePlus Watch 3 (Wear OS 5)

An app (`MainActivity`: live, next and last for each, in the watch face's colours) and a watch-face widget
(`NextUpComplication`, LONG_TEXT and SHORT_TEXT, every 15 minutes, tap opens the app). Data in `Feed.java`:
ESPN's public cricket scoreboard (India sides; properly live), TheSportsDB free key 123 (Arsenal 133604:
next and last; no live score on the free tier, so "On now" from kick-off for two hours), Jolpica-F1 (next
race; last race's podium and Ferraris). The widget's pick (`Feed.headline`, main India side only): India
live; else the soonest event in 24 hours; else anything else live; else the next further on; else the latest result. The Gunners x Scuderia face (`~/Afterglow/watchface`) uses it in its
bottom slot by default; a face keeps a slot's earlier choice across updates, so reinstall it to reset.

    ./build.sh                              # -> build/watchsports.apk
    adb -s <watch> push build/watchsports.apk /data/local/tmp/ws.apk   # streamed installs fail over the watch's Wi-Fi
    adb -s <watch> shell pm install -r /data/local/tmp/ws.apk && adb -s <watch> shell rm /data/local/tmp/ws.apk

Each sport is tried twice, and on failure its last good answer (cache dir, 12 h, minus fixtures since started
and old live scores) stands in: the watch reaches the internet through the phone and a request can time out.
On the face's line Arsenal is "ARS"; Arsenal fixtures use "vs", and Hull City shortens to "Hull" so the team and
local kick-off time fit cleanly together.

Plain Java; the only library is androidx.wear.watchface:watchface-complications-data-source. Feed.java runs on
a computer too (org.json jar) to check the feeds against live data.


The watch-face widget shows only India's main men's side (ESPN displayName exactly "India"): `Feed.headline` drops
India A, women and under-19s (the user's request, 2026-11-03). The app itself still lists every India side.

Two sections (2026-11-07): `MainActivity` organizes content into "MY FAVOURITES" (India cricket, Arsenal, Formula 1)
and "OTHER SCORES" (capturing live and top recent matches across international cricket, football/soccer, and tennis
from ESPN scoreboard feeds). The watch-face complication continues to strictly feature the user's favourites.

Match details (2026-11-04, v1.1): tapping a card opens `DetailActivity`, which fetches `Details.load(sport, ref)` only
then (the widget never does): cricket from ESPN's match summary (`site.web.api.espn.com/.../cricket/<league>/summary?event=<id>`:
toss/result, venue, each innings' batters (runs, balls, * not out) and bowlers O-M-R-W from `rosters[].roster[].linescores`
by period), Arsenal from `lookupevent.php` + the Premier League table (top 4 + Arsenal), F1 the weekend's sessions
(next) or the top 10 + Ferraris and fastest lap (last), plus the championship top 3 + Ferraris. `Feed.Item.ref`
carries "league/event", the TheSportsDB event id, or "next"/"last". A live match reloads every minute while on
screen only. Checked on a computer against live feeds (org.json jar) before installing.
The widget (3 Nov) only goes online when live, within 20 min of a start, or every 3 h (battery).
v9 (2026-11-19): live India cricket carries `end` (start + its format's length; the format from ESPN's
`class.eventType`, since league names are series like "India tour of New Zealand 2026/27") so a cached live
match is dropped only once surely over. At stumps (`fullStatus.type` id 112) it carries `resume` (first day's
start + N days − 30 min): the widget shows "STUMPS" and checks every 3 h until near `resume` instead of every
15 min all night (battery). `Feed.parseCricket(json, out)` is testable; `ESPN_SNAPSHOT=<file>` runs
`testStumpsSnapshot` against a saved scoreboard response.
Installed on the watch 2026-11-19 22:14 (it had been on the 12 Nov v8 until then). Pairing: Wireless debugging →
Pair new device, `adb pair <ip:pairport> <code>`, connect port from `adb mdns services`. Turn debugging off after.
v10 (2026-11-19, 1.2): the app opens on a hero card (the widget's pick: team badges, the score or a live
countdown big, "Play resumes in" at stumps); the crown scrolls; the time sits at the top. The widget's
upcoming line is a TimeDifferenceComplicationText ("in 2h 14m", "play in 3h 51m" at stumps) that the watch
counts down itself (no wake-ups). Battery: opening the app marks the cache fresh (`appAt`), so the widget no
longer re-fetches everything straight after; between the 3-hourly full checks only the live/next sport goes
online (`Feed.load(cache, false, only)`), the rest from cache. Installed 23:07 and checked on the watch.
v11 (2026-11-19, 1.3; built, not yet installed): the widget sends a sport icon (`art/icons.py` writes
`res/drawable/ic_{cricket,football,f1}.xml`; the face tints it) and `NextUpComplication.faceLine()` writes a
line made for the face's 248 px box at 17 px after the icon (~31 characters): single-space " · ", F1 without
"GP" (`shortRace`), results without the day, "Sat 23:00" this week / "5 Dec 23:00" later, stumps "Day N in 16h"
(whole hours; "· Stumps" when both innings leave no room). Tested in `FeedTest.testFaceLines`. Needs face v15.
v12 (2026-11-20, 1.4; built, not yet installed): race week (next GP within 7 days) the widget's icon is the
circuit (`res/drawable/ic_track_<circuitId>.xml`; the app's F1 hero card draws `track_<circuitId>` large);
`art/icons.py` makes both from `art/circuits/*.geojson` (bacinger/f1-circuits, MIT; Jolpica circuitId ->
file in `icons.CIRCUITS`; add a new venue there). `RailComplication` (RANGED_VALUE, never online, UPDATE_PERIOD 0)
feeds the face's rail: 0-100 = how near the next start is over its last day, 100 = live, 100 + day = a live
Test; NextUpComplication writes prefs "rail" and asks it to redraw only when that changes. Needs face v16.
v13 (2026-11-20, 1.5): (1) stumps no longer sticks: a check that reached no feed doesn't count as done
(`Feed.lastFetched`), no network means no attempt (`hasNetwork`), and a Test at stumps counts as live from 20 min
before the next day's start (`liveNow`); once that start has passed without news the line reads "NZ 243/5 ·
Day 2 on" (label PLAY) instead of STUMPS. (2) Monthly face photos: `wallpapers/make_month.py` picks 8 photos per
theme from Commons (sources + filters at its top), processes them like the face's walls (date band per design
ink: DARK_INK must match watchface date_contrast), and publishes `wallpapers/<YYYY-MM>/` + `current.json`;
in the afterglow repo a GitHub Action (`wallpapers/workflow/watch-wallpapers.yml`) runs it on the 1st. On the
watch, `Wallpapers.refresh` downloads a newer set (<= every 6 h until it arrives; also when the app opens) and
`WallpaperComplication` (PHOTO_IMAGE, today + tomorrow-from-midnight timeline, every 6 h) feeds face slot 6.
Publish with `./sync_to_afterglow.sh "msg"`: it keeps the Action's photo sets on GitHub as they are.
v15 (2026-11-20, installed and checked on the watch 07:42): the photo widget's manifest type must be the old
name LARGE_IMAGE (PHOTO_IMAGE in SUPPORTED_TYPES matches nothing: the face's default never bound and the picker
showed only "Empty"); the rail's data carries text, title and a tap action like the FPL dial's (a bare value
never drew). Both log "WatchSports" lines per request. Seen on the watch: today's downloaded photo, the rail's
Test-day dashes (2 of 5), "LIVE · NZ 368 · IND 0/0"; tapping the pill still opens the app.

v16 (2026-11-20, 1.6): Moments buzz (`Moments`: wickets per side from the score line, India take one = two taps,
lose one = long buzz, results = three taps; only on changes since the last check, rides on the widget's/app's
existing fetches; Settings switch in the app). App visuals (`Visuals`, only animate while on screen): lap ring
round the screen edge (`Ring`: countdown in the last 24 h, Test days 5 segments, overs of 20/50, Arsenal minutes,
F1 session time; sweeps in), breathing LIVE dot, F1 weekend stations (`Weekend`, from `Item.sessions`), Ferrari grid
strip (20 bars, Ferraris lit). Tests in FeedTest (wickets, moments, ring, weekend).

v18 (2026-11-23, 1.8): (1) the face's widget takes turns (`Feed.headlines`: every
live favourite in parallel, else the soonest upcoming favourite plus any starting within 3 h of it (CLOSE_MS), else headline()); `NextUpComplication` answers with a
ComplicationDataTimeline that alternates every 15 s for 30 min (the face switches by itself, no wake-ups); the rail
follows the soonest. (2) Other scores football: only Premier League, Champions League, LaLiga, Ligue 1, in that order
(`FOOTBALL_LEAGUES`; ESPN site scoreboards per league, today + yesterday, live then newest results, 3 per league);
the old all-leagues header feed is gone. `Feed.get` unpacks gzip (those scoreboards send it unasked).

Face line: Arsenal fixtures as 3-letter club codes (`NextUpComplication.teamCodes`: "NEW vs ARS", "ARS vs BVB"), so the kick-off time fits.

v19 (2026-11-26, 1.9; installed 21:24, exact alarm checked on the watch): Live mode (`LiveMode`, Settings switch, off by default) for all
favourites. On: the sports in play (`LiveMode.due`) fetched every 2 min (exact alarm -> receiver, 30 s wakelock;
~9 min in doze), widget told to redraw (sets `appAt` so it doesn't re-fetch); waits for the start / through stumps;
turns itself off when the match or F1 session it saw ends, when nothing is within 24 h, or after 30 min with no
answer. The app reloads those sports every 2 min while on screen in Live mode. New live data (used whenever a
match is on, Live mode or not): Arsenal score + minute from ESPN (`arsenalLive`: team 359 schedule -> league
scoreboard; any competition; FT turns the item into a result), F1 running order + Ferraris from ESPN's f1
scoreboard (`applyF1Order`; unverified live, ESPN's order during a session not yet seen). Any F1 session (FP,
quali, sprint: 1 h; race 2 h) now counts as live, not only the race. Tests: testArsenalLiveScore, testF1Order,
testLiveModeDue.

v20 (2026-11-27, 2.0; built): Live mode is smarter (`LiveMode`): it picks whichever favourite is live, follows it
(stumps: waits for the next day), and when that match is over switches off with a "Live mode off · match over"
notification (the result). With no favourite live it waits offline (one wake an hour, cache only; wakes for a
known start) and sends an hourly reminder ("Live mode on · no favourite live · Next: ...", Turn off button;
silent 23:00-07:00); after 24 h of nothing live it switches off. The switch's toast says what it will follow.
The app shows the cached scores at once on open, then always fetches fresh; while on screen it reloads the live
favourite every minute, Live mode or not. Tests: testLiveModeNight, testLiveModeStumpsIsNotDue.
RULE (user, 2026-11-27): Live mode is only ever switched ON by the user (Settings switch). Never auto-enable it,
even when a favourite is playing; automation is for switching it OFF (match over, 24 h idle, Turn off button).
IPL (2026-11-27, user: "Ind cricket should also include IPL", every match): `Feed.isIpl` (ESPN league id 8048 or
name "Indian Premier League") in the same cricket header feed; IPL items are favourites (`senior` = favourite,
`tag` "IPL", shortTitle "IPL"), excluded from Other scores, no per-wicket buzz (result buzz only). App section
"India & IPL cricket". Untested against live IPL data (ESPN has none out of season): check in late March 2027.

v21 (2026-11-27, 2.1; built, not installed): Battery watchdog (`BatteryGuard`, Settings switch, on by default; user
chose Wi-Fi checks + fast drain). Non-waking inexact alarm every 15 min (runs only when the watch is awake). Notifies
once per problem until it clears: Wireless debugging on 30 min ("Turn off" button: needs `pm grant
com.balaji.watchsports android.permission.WRITE_SECURE_SETTINGS`); Wi-Fi + Bluetooth proxy both up for 30 min while
not charging (Settings screen holding Wi-Fi); drain > 3 %/h over >= 90 min with screen on < 10% (screen time from
usage events: `appops set com.balaji.watchsports GET_USAGE_STATS allow`; without it, total rate > 4.5 %/h). Quiet
23:00-07:00 unless > 6 %/h. Install: grant both after pm install.
v21 installed 2026-11-27 08:55 (grants done). Also: the widget goes online at most every 12 min (`MIN_GAP`, prefs
"onlineAt"): on 27 Nov Wear OS asked it every 3-5 min for ~30 min and a live match fetched each time (near-live
scores with Live mode off). Requests are logged ("nextup request id=..", "nextup online=.. spaced=..").

v2.2 (2026-11-28): follow one match. Every match screen (`DetailActivity`, now also for other-scores cards, which
show their score line instead of a details page) has a **Live scores ON/OFF** button: ON = `LiveMode.follow(item)`
(Live mode on for that match only, any sport the app lists), OFF = `unfollow` (Live mode off). The face is
separate (`Pin`, below). Identity (`LiveMode.key`): India cricket/Arsenal by event id (Arsenal's head turns into
the score), F1 and other scores by sport/feed/head. `tickFollow` fetches only that match's feed (other scores:
`Feed.loadOther`, one request: ESPN cricket, tennis, or the one football league via `Item.competition`), every
2 min while in play; waits for its start; switches off with the result when it's over or gone from the feed, or
after 24 h not live. Face lines for followed football/tennis: `NextUpComplication.otherLine` ("RMA 2–1 BAR · 67'",
"SIN v ALC · LIVE"); tennis icon `ic_tennis`. The user's rule still holds: only their tap turns it on.
Same day, split: **Show on watch face** is its own switch (`Pin`, prefs "pin"), shown for any not-finished match,
with or without Live scores. Pinned only: the widget fetches that match's feed itself at its usual pace (`Pin.due`:
on, within 20 min of start, or not found yet; at most every MIN_GAP ~12-15 min; `Pin.fetch` = one sport or
`Feed.loadOther`); with Live scores on too, Live mode's 2-min fetches set `appAt` and the widget stays offline.
`Pin.current` unpins 2 h after the result, when the feed drops it after it was seen, or after 7 days unseen. Cards
in the app say "· FOLLOWING" / "· ON FACE".
v2.3 (2026-11-30): live cricket on the face (`cricketLine`): the side batting now comes first with only its current
innings, then one fact: "need 45 off 30" (limited-overs chase), "need 303" (Test chase), "lead by 417" / "trail by 236"
(Test), "31 ov" (first innings), else each side's latest innings at a break. Stumps adds "Day N in 16h" or "Stumps" only
if it fits: `fits()` measures with Barlow SemiBold 23 px widths (the face's font) against the 248 px bar. No "LIVE ·"
prefix any more (the rail shows live). The app's own cards are unchanged.

v2.7 (2026-12-05, installed + seen on the watch): a face line too wide for the bar shows as two halves taking turns
every 8 s (`NextUpComplication.faceLines`; live F1 "Abu Dhabi · FP3 · RUS leads" ⇄ "FP3 · LEC P6 · HAM P7", race
"Lap 23" for the session; others keep the first part on each half while it leaves room). Live F1 had gone through
`cricketLine` (no race name, cut off). HOW: this face runtime IGNORES complication timelines (it held all entries and
stayed on the first: seen 5 Dec, so the v1.8 15-s match alternation never showed either). Long text now carries the
first half in TEXT and the second in TITLE (+ its sport icon as SMALL_IMAGE); the face (watchface make_face_cf.py,
slot 2) draws TEXT/MONOCHROMATIC_IMAGE when [SECOND] % 16 < 8, else TITLE/SMALL_IMAGE. One line only: the title
repeats it. A split line takes the slot first; else two matches share it (a different pair each answer when 3+).
Short text keeps the timeline (other faces). Test: testFaceLinePages. Face backup: backups/watchface-v26-2026-12-05.
