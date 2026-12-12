package com.balaji.watchsports;

import org.junit.Test;
import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;

public class FeedTest {

    @Test
    public void testOtherSportConstantExists() {
        assertEquals(3, Feed.OTHER);
    }

    @Test
    public void testHeadlineIgnoresOtherScores() {
        long now = System.currentTimeMillis();
        List<Feed.Item> items = new ArrayList<>();

        Feed.Item otherLive = new Feed.Item();
        otherLive.sport = Feed.OTHER;
        otherLive.live = true;
        otherLive.head = "Coventry City v Everton";
        otherLive.body = "1-3 · FT";
        items.add(otherLive);

        Feed.Item arsenal = new Feed.Item();
        arsenal.sport = Feed.FOOTBALL;
        arsenal.past = true;
        arsenal.time = now - 3600_000L;
        arsenal.head = "Arsenal 2–0 Chelsea";
        arsenal.body = "Won · Yesterday";
        items.add(arsenal);

        // headline should pick Arsenal, not the "OTHER" score, even if OTHER is live
        Feed.Item picked = Feed.headline(items, now);
        assertNotNull(picked);
        assertEquals(Feed.FOOTBALL, picked.sport);
        assertEquals("Arsenal 2–0 Chelsea", picked.head);
    }

    @Test
    public void testParseOtherCricket() throws Exception {
        String json = "{\"sports\":[{\"leagues\":[{\"name\":\"Bilateral Series\",\"events\":[{" +
                "\"name\":\"Bangladesh v West Indies\",\"shortName\":\"BAN v WI\",\"status\":\"in\"," +
                "\"competitors\":[{\"displayName\":\"Bangladesh\",\"abbreviation\":\"BAN\",\"score\":\"210/7\"}," +
                "{\"displayName\":\"West Indies\",\"abbreviation\":\"WI\",\"score\":\"356\"}]}]}]}]}";

        List<Feed.Item> list = new ArrayList<>();
        Feed.parseOtherCricket(json, list);

        assertFalse(list.isEmpty());
        Feed.Item item = list.get(0);
        assertEquals(Feed.OTHER, item.sport);
        assertEquals("CRICKET", item.tag);
        assertTrue(item.live);
        assertEquals("BAN v WI", item.head);
        assertTrue(item.body.contains("BAN 210/7"));
        assertTrue(item.body.contains("WI 356"));
    }

    @Test
    public void testLeagueFootball() throws Exception {
        String today = "{\"events\":[{\"id\":\"1\",\"date\":\"2026-11-23T20:00Z\",\"status\":{\"type\":{\"state\":\"in\",\"shortDetail\":\"63'\"}},\"competitions\":[{\"competitors\":[{\"homeAway\":\"home\",\"score\":\"1\",\"team\":{\"displayName\":\"Brentford\"}},{\"homeAway\":\"away\",\"score\":\"0\",\"team\":{\"displayName\":\"Everton\"}}]}]},{\"id\":\"2\",\"date\":\"2026-11-23T15:00Z\",\"status\":{\"type\":{\"state\":\"pre\",\"shortDetail\":\"Scheduled\"}},\"competitions\":[{\"competitors\":[{\"homeAway\":\"home\",\"score\":\"0\",\"team\":{\"displayName\":\"Leeds\"}},{\"homeAway\":\"away\",\"score\":\"0\",\"team\":{\"displayName\":\"Wolves\"}}]}]}]}";
        String yday = "{\"events\":[{\"id\":\"3\",\"date\":\"2026-11-22T14:00Z\",\"status\":{\"type\":{\"state\":\"post\",\"shortDetail\":\"FT\"}},\"competitions\":[{\"competitors\":[{\"homeAway\":\"home\",\"score\":\"1\",\"team\":{\"displayName\":\"Coventry City\"}},{\"homeAway\":\"away\",\"score\":\"3\",\"team\":{\"displayName\":\"Everton\"}}]}]},{\"id\":\"4\",\"date\":\"2026-11-22T17:30Z\",\"status\":{\"type\":{\"state\":\"post\",\"shortDetail\":\"FT\"}},\"competitions\":[{\"competitors\":[{\"homeAway\":\"home\",\"score\":\"2\",\"team\":{\"displayName\":\"Arsenal\"}},{\"homeAway\":\"away\",\"score\":\"0\",\"team\":{\"displayName\":\"Chelsea\"}}]}]},{\"id\":\"5\",\"date\":\"2026-11-22T19:45Z\",\"status\":{\"type\":{\"state\":\"post\",\"shortDetail\":\"FT\"}},\"competitions\":[{\"competitors\":[{\"homeAway\":\"home\",\"score\":\"2\",\"team\":{\"displayName\":\"Fulham\"}},{\"homeAway\":\"away\",\"score\":\"2\",\"team\":{\"displayName\":\"Spurs\"}}]}]},{\"id\":\"6\",\"date\":\"2026-11-22T12:30Z\",\"status\":{\"type\":{\"state\":\"post\",\"shortDetail\":\"FT\"}},\"competitions\":[{\"competitors\":[{\"homeAway\":\"home\",\"score\":\"0\",\"team\":{\"displayName\":\"Burnley\"}},{\"homeAway\":\"away\",\"score\":\"1\",\"team\":{\"displayName\":\"Newcastle\"}}]}]}]}";
        List<Feed.Item> list = new ArrayList<>();
        Feed.parseLeagueFootball(java.util.Arrays.asList(today, yday), "Premier League", list);
        assertEquals(Feed.PER_LEAGUE, list.size());
        Feed.Item live = list.get(0);
        assertTrue("in play comes first", live.live);
        assertEquals("Brentford v Everton", live.head);
        assertTrue(live.body.startsWith("1–0"));
        assertTrue(live.body.endsWith("Premier League"));
        // then results, newest first; Arsenal's left to the favourites; not-started ones left out
        assertEquals("Fulham v Spurs", list.get(1).head);
        assertEquals("Coventry City v Everton", list.get(2).head);
        assertTrue(list.get(2).body.contains("1–3") && list.get(2).body.contains("FT"));
        for (Feed.Item i : list) {
            assertEquals(Feed.OTHER, i.sport);
            assertEquals("FOOTBALL", i.tag);
            assertFalse(i.head.contains("Arsenal"));
            assertFalse(i.head.contains("Leeds"));
        }
    }

    @Test
    public void testFootballLeaguesAndOrder() {
        String[] slugs = new String[Feed.FOOTBALL_LEAGUES.length];
        for (int i = 0; i < slugs.length; i++) slugs[i] = Feed.FOOTBALL_LEAGUES[i][0];
        org.junit.Assert.assertArrayEquals(new String[]{"eng.1", "uefa.champions", "esp.1", "fra.1"}, slugs);
    }

    @Test
    public void testParseOtherTennis() throws Exception {
        String json = "{\"sports\":[{\"leagues\":[{\"name\":\"ATP\",\"events\":[{" +
                "\"name\":\"Rolex Paris Masters\",\"shortName\":\"Rolex Paris Masters\",\"status\":\"in\"," +
                "\"competitors\":[{\"displayName\":\"Carlos Alcaraz\",\"score\":\"6-4 4-2\"}," +
                "{\"displayName\":\"Casper Ruud\",\"score\":\"4-6 2-4\"}]}]}]}]}";

        List<Feed.Item> list = new ArrayList<>();
        Feed.parseOtherTennis(json, list);

        assertFalse(list.isEmpty());
        Feed.Item item = list.get(0);
        assertEquals(Feed.OTHER, item.sport);
        assertEquals("TENNIS", item.tag);
        assertTrue(item.live);
        assertEquals("Carlos Alcaraz v Casper Ruud", item.head);
        assertTrue(item.body.contains("6-4 4-2"));
    }

    @Test
    public void testOtherCricketFiltersIndia() throws Exception {
        String json = "{\"sports\":[{\"leagues\":[{\"name\":\"India tour of NZ\",\"events\":[{" +
                "\"name\":\"New Zealand v India\",\"shortName\":\"NZ v IND\",\"status\":\"in\"," +
                "\"competitors\":[{\"displayName\":\"New Zealand\",\"abbreviation\":\"NZ\",\"score\":\"240\"}," +
                "{\"displayName\":\"India\",\"abbreviation\":\"IND\",\"score\":\"150/2\"}]}]}]}]}";

        List<Feed.Item> list = new ArrayList<>();
        Feed.parseOtherCricket(json, list);

        // India matches are handled by the main cricket feed, so parseOtherCricket must drop it
        assertTrue(list.isEmpty());
    }

    @Test
    public void testTeamCodes() {
        assertEquals("ARS vs BVB", NextUpComplication.teamCodes("Arsenal v Borussia Dortmund"));
        assertEquals("NEW 1–2 ARS", NextUpComplication.teamCodes("Newcastle United 1–2 Arsenal"));
        assertEquals("ARS vs PSG", NextUpComplication.teamCodes("Arsenal v Paris Saint-Germain"));
        assertEquals("BHA vs ARS", NextUpComplication.teamCodes("Brighton & Hove Albion v Arsenal"));
        assertEquals("VER", NextUpComplication.teamCode("Hellas Verona"));      // not in the list: first 3 letters
        assertEquals("KÖL", NextUpComplication.teamCode("1. FC Köln"));
        assertEquals("HUL", NextUpComplication.teamCode("Hull City"));
        // the line fits with the time: "ARS vs BVB · Wed 01:30" is well under the face's ~31 characters
        assertTrue(("ARS vs BVB · Wed 01:30").length() <= 31);
    }

    @Test
    public void testHeadlinesAlternateCloseUpcoming() {
        long now = 1_800_000_000_000L, h = 3600_000L;
        Feed.Item ars = new Feed.Item(); ars.sport = Feed.FOOTBALL; ars.head = "Arsenal v Dortmund"; ars.time = now + 5 * h;
        Feed.Item f1 = new Feed.Item(); f1.sport = Feed.F1; f1.head = "Abu Dhabi GP"; f1.time = now + 7 * h;      // 2 h after
        Feed.Item ind = new Feed.Item(); ind.sport = Feed.CRICKET; ind.senior = true; ind.head = "India v NZ"; ind.time = now + 9 * 24 * h;
        Feed.Item other = new Feed.Item(); other.sport = Feed.OTHER; other.head = "Leeds v Wolves"; other.time = now + h;
        List<Feed.Item> hl = Feed.headlines(java.util.Arrays.asList(f1, ind, ars, other), now);
        assertEquals("close together (2 h apart): both take turns", 2, hl.size());
        assertEquals("Arsenal v Dortmund", hl.get(0).head);
        assertEquals("Abu Dhabi GP", hl.get(1).head);
        f1.time = now + 30 * h;                                                                                   // a day later
        hl = Feed.headlines(java.util.Arrays.asList(f1, ind, ars), now);
        assertEquals("far apart: only the soonest", 1, hl.size());
        assertEquals("Arsenal v Dortmund", hl.get(0).head);
        f1.time = now + 5 * h + 3 * h;                                                                            // exactly 3 h later
        assertEquals("3 h apart still counts as close", 2, Feed.headlines(java.util.Arrays.asList(f1, ars), now).size());
        assertEquals("only one upcoming: just that one", 1, Feed.headlines(java.util.Arrays.asList(ars), now).size());
    }

    @Test
    public void testHeadlinesParallelLive() {
        long now = 1_800_000_000_000L;
        Feed.Item a = new Feed.Item(); a.sport = Feed.FOOTBALL; a.head = "Arsenal v Chelsea"; a.live = true; a.time = now - 20 * 60_000L;
        Feed.Item c = new Feed.Item(); c.sport = Feed.CRICKET; c.senior = true; c.head = "NZ v IND"; c.live = true; c.time = now - 3 * 3600_000L;
        Feed.Item f1 = new Feed.Item(); f1.sport = Feed.F1; f1.head = "Abu Dhabi GP"; f1.time = now + 3600_000L;
        List<Feed.Item> hl = Feed.headlines(java.util.Arrays.asList(f1, a, c), now);
        assertEquals("two live at once: both take turns (the upcoming one waits)", 2, hl.size());
        assertTrue(hl.get(0).live && hl.get(1).live);
    }

    @Test
    public void testHeadlinesLiveFirst() {
        long now = 1_800_000_000_000L;
        Feed.Item live = new Feed.Item(); live.sport = Feed.FOOTBALL; live.head = "Arsenal v Chelsea"; live.live = true;
        live.time = now - 20 * 60_000L; live.end = now + 90 * 60_000L;
        Feed.Item f1 = new Feed.Item(); f1.sport = Feed.F1; f1.head = "Abu Dhabi GP"; f1.time = now + 30 * 3600_000L;
        List<Feed.Item> h = Feed.headlines(java.util.Arrays.asList(f1, live), now);
        assertEquals(1, h.size());
        assertEquals("a live favourite takes the widget", "Arsenal v Chelsea", h.get(0).head);
    }

    @Test
    public void testLiveCricketHeadline() {
        long now = System.currentTimeMillis();
        List<Feed.Item> items = Feed.load();
        System.out.println("Total items loaded: " + items.size());
        for (Feed.Item i : items) {
            System.out.println("Item: sport=" + i.sport + " head=" + i.head + " live=" + i.live + " past=" + i.past + " senior=" + i.senior + " body=" + i.body);
        }
        Feed.Item h = Feed.headline(items, now);
        System.out.println("Headline picked: " + (h != null ? (h.head + " | live=" + h.live + " | senior=" + h.senior + " | body=" + h.body) : "null"));
        assertNotNull(h);
    }

    @Test
    public void testCricketLengthFromFormat() {
        assertEquals(5 * 24 * 3600_000L, Feed.cricketLength("Test"));
        assertEquals(5 * 24 * 3600_000L, Feed.cricketLength("First-class"));
        assertEquals(9 * 3600_000L, Feed.cricketLength("ODI"));
        assertEquals(4 * 3600_000L, Feed.cricketLength("T20"));
        // A series name says nothing of the format: the short default (why the format now comes from ESPN's class)
        assertEquals(4 * 3600_000L, Feed.cricketLength("India tour of New Zealand 2026/27"));
    }

    @Test
    public void testStumpsResumeCountsAsNextStart() {
        long now = System.currentTimeMillis();
        Feed.Item test = new Feed.Item();
        test.sport = Feed.CRICKET;
        test.senior = true;
        test.live = true;
        test.time = now - 8 * 3600_000L;
        test.resume = now + 15 * 3600_000L;
        List<Feed.Item> items = new ArrayList<>();
        items.add(test);
        assertEquals(test.resume, Feed.nextStart(items, now));
        test.resume = 0; // in play: no "next start" from it (the live flag drives the checks)
        assertEquals(0, Feed.nextStart(items, now));
    }

    @Test
    public void testCachedLiveTestKeptUntilItsEnd() throws Exception {
        long now = System.currentTimeMillis();
        java.io.File dir = java.nio.file.Files.createTempDirectory("ws").toFile();
        String day2 = "{\"sport\":0,\"live\":true,\"time\":" + (now - 30 * 3600_000L) + ",\"senior\":true,\"comp\":\"Test\","
                + "\"end\":" + (now + 90 * 3600_000L) + ",\"head\":\"NZ v IND\"}";
        String over = "{\"sport\":0,\"live\":true,\"time\":" + (now - 6 * 24 * 3600_000L) + ",\"senior\":true,\"comp\":\"Test\","
                + "\"end\":" + (now - 24 * 3600_000L) + ",\"head\":\"SA v IND\"}";
        java.nio.file.Files.write(new java.io.File(dir, "sport0.json").toPath(), ("[" + day2 + "," + over + "]").getBytes("UTF-8"));
        List<Feed.Item> got = Feed.cached(dir);
        assertEquals(1, got.size());
        assertEquals("NZ v IND", got.get(0).head);
    }

    @Test
    public void testStumpsSnapshot() throws Exception {
        String path = System.getenv("ESPN_SNAPSHOT"); // a saved scoreboard/header response, when checking by hand
        if (path == null) return;
        List<Feed.Item> list = new ArrayList<>();
        Feed.parseCricket(new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(path)), "UTF-8"), list);
        for (Feed.Item i : list) System.out.println("SNAP " + i.head + " live=" + i.live + " comp=" + i.competition
                + " end=" + new java.util.Date(i.end) + " resume=" + (i.resume == 0 ? "-" : new java.util.Date(i.resume).toString()));
    }

    @Test
    public void testFollowedOtherLines() {
        long now = System.currentTimeMillis();
        // followed from other scores (v2.2): football with codes and the minute, tennis by surname
        assertEquals("RMA 2–1 BAR · 67'", line(false, now, "LIVE", "Real Madrid v Barcelona", "2–1  ·  67'  ·  LaLiga", "FTB", "2–1", "0"));
        assertEquals("RMA 2–1 BAR · FT", line(false, now, "FOOTBALL", "Real Madrid v Barcelona", "2–1  ·  FT  ·  LaLiga", "FTB", "FT", "0"));
        assertEquals("SIN v ALC · LIVE", line(false, now, "LIVE", "Jannik Sinner v Carlos Alcaraz", "6 4 | 3 6", "TEN", "LIVE", "0"));
    }

    @Test
    public void testFaceLines() {
        long now = System.currentTimeMillis(), soon = now + 2 * 3600_000L, nextWeek = now + 3 * 24 * 3600_000L,
                later = now + 20 * 24 * 3600_000L;
        // {label, head, body, shortTitle, shortText, start, day}
        assertEquals("NZ 243/5 · Day 2 in ^1", line(true, now, "STUMPS", "NZ v IND", "NZ 243/5 (82 ov)", "IND", "LIVE", "" + soon, "2"));
        assertEquals("NZ 140/4 · lead by 354", line(true, now, "STUMPS", "NZ v IND", "NZ 312 & 140/4 (50 ov)  ·  IND 98", "IND", "LIVE", "" + soon, "4"));
        assertEquals("NZ 243/5 · Play in ^1", line(true, now, "STUMPS", "NZ v IND", "NZ 243/5 (82 ov)", "IND", "LIVE", "" + soon)); // saved by v10
        assertEquals("IND 40/3 · trail by 203", line(false, now, "LIVE", "NZ v IND", "NZ 243  ·  IND 40/3 (9 ov)", "IND", "40/3", "0", ""));
        assertEquals("IND 22/1 · lead by 9", line(false, now, "LIVE", "NZ v IND", "IND 410/8 & 22/1 (6 ov)  ·  NZ 243 & 180", "IND", "22/1", "0", ""));
        // 2026-11-30: the side batting first and what it needs, so the bar isn't cut off.
        assertEquals("IND 115/1 · need 303 · Stumps", line(true, now, "STUMPS", "NZ v IND", "NZ 356 & 307/5d  ·  IND 246 & 115/1 (52 ov, target 418)", "IND", "115/1", "" + soon, "5"));
        assertEquals("IND 115/1 · need 303", line(false, now, "LIVE", "NZ v IND", "NZ 356 & 307/5d  ·  IND 246 & 115/1 (52 ov, target 418)", "IND", "115/1", "0", ""));
        assertEquals("IND 98/2 · need 7 off 56", line(false, now, "LIVE", "IND v PAK", "IND 98/2 (10.4/20 ov, target 105)  ·  PAK 104", "IND", "98/2", "0", ""));
        assertEquals("IND 65/2 · 6.4 ov", line(false, now, "LIVE", "IND v PAK", "PAK  ·  IND 65/2 (6.4/20 ov)".replace("PAK  ·  ", ""), "IND", "65/2", "0", ""));
        assertEquals("IND 182/3 · 31 ov", line(false, now, "LIVE", "IND v SA", "IND 182/3 (31/50 ov)", "IND", "182/3", "0", ""));
        assertEquals("NZ 307/5d · IND 246", line(false, now, "LIVE", "NZ v IND", "NZ 356 & 307/5d  ·  IND 246", "IND", "246", "0", ""));
        assertEquals("NZ 307/5 · lead by 417", line(false, now, "LIVE", "NZ v IND", "NZ 356 & 307/5 (70 ov)  ·  IND 246", "IND", "246", "0", ""));
        assertEquals("IND 120/3 · level", line(false, now, "LIVE", "NZ v IND", "NZ 120  ·  IND 120/3 (40 ov)", "IND", "120/3", "0", ""));
        assertEquals("NEW vs ARS · in ^1", line(true, now, "ARSENAL", "Newcastle United v Arsenal", "Sat 21 Nov 23:00  ·  Premier League", "ARS", "23:00", "" + soon, ""));
        assertEquals("NFO vs ARS · in ^1", line(true, now, "ARSENAL", "Nottingham Forest v Arsenal", "Sat 21 Nov 23:00  ·  Premier League", "ARS", "23:00", "" + soon, ""));
        assertEquals("NEW vs ARS · Sat 23:00", line(false, now, "ARSENAL", "Newcastle United v Arsenal", "Sat 21 Nov 23:00  ·  Premier League", "ARS", "23:00", "" + nextWeek, ""));
        assertEquals("NEW vs ARS · 5 Dec 23:00", line(false, now, "ARSENAL", "Newcastle United v Arsenal", "Sat 5 Dec 23:00  ·  Premier League", "ARS", "23:00", "" + later, ""));
        assertEquals("NEW 1–2 ARS · Won", line(false, now, "ARSENAL", "Newcastle United 1–2 Arsenal", "Won  ·  Yesterday", "ARS", "W 2-1", "0", ""));
        assertEquals("NEW vs ARS · LIVE", line(false, now, "LIVE", "Newcastle United v Arsenal", "On now · score at full time", "ARS", "LIVE", "0", ""));
        assertEquals("Las Vegas · FP1 in ^1", line(true, now, "F1", "Las Vegas GP", "Tomorrow 06:00  ·  FP1", "F1", "06:00", "" + soon, ""));
        assertEquals("Las Vegas · Tmrw 06:00 · FP1", line(false, now, "F1", "Las Vegas GP", "Tomorrow 06:00  ·  FP1", "F1", "06:00", "" + nextWeek, ""));
        assertEquals("Abu Dhabi · Quali in ^1", line(true, now, "F1", "Abu Dhabi GP", "Sat 5 Dec 14:00  ·  Qualifying", "F1", "14:00", "" + soon, ""));
        assertEquals("Brazilian · LEC P8 · HAM P9", line(false, now, "F1", "Brazilian GP", "Podium NOR VER HAD  ·  Ferrari LEC P8, HAM P9", "F1", "LEC P8", "0", ""));
        assertEquals("Saudi · LEC P10 · HAM P12", line(false, now, "F1", "Saudi Arabian GP", "Podium VER NOR PIA  ·  Ferrari LEC P10, HAM P12", "F1", "LEC P10", "0", ""));
    }

    @Test
    public void testFaceLinePages() {
        long now = 1_000_000_000_000L;
        // Live F1 (cut off on 5 Dec 2026): the race and leader, then the Ferraris, taking turns.
        java.util.List<String> f1 = NextUpComplication.faceLines(new String[]{"LIVE", "Abu Dhabi GP", "FP3  ·  RUS leads  ·  LEC P6 HAM P7", "F1", "LEC P6", "0", "", ""}, false, now);
        assertEquals(java.util.Arrays.asList("Abu Dhabi · FP3 · RUS leads", "FP3 · LEC P6 · HAM P7"), f1);
        java.util.List<String> race = NextUpComplication.faceLines(new String[]{"LIVE", "Saudi Arabian GP", "Lap 23  ·  VER leads  ·  LEC P14 HAM P17", "F1", "LEC P14", "0", "", ""}, false, now);
        assertEquals("Saudi · Lap 23 · VER leads", race.get(0));
        assertEquals("Lap 23 · LEC P14 · HAM P17", race.get(1));
        for (String s : f1) assertTrue(s, NextUpComplication.fits(s));
        for (String s : race) assertTrue(s, NextUpComplication.fits(s));
        // A line that fits stays one page.
        assertEquals(1, NextUpComplication.faceLines(new String[]{"F1", "Qatar GP", "Podium ANT RUS PIA  ·  Ferrari HAM P6, LEC P7", "F1", "HAM P6", "0", "", ""}, false, now).size());
        // Anything else too wide: the first part stays, the rest shared out over pages that fit.
        java.util.List<String> other = NextUpComplication.faceLines(new String[]{"SPORTS", "Borussia Mönchengladbach v Eintracht Frankfurt", "Sat 5 Dec 20:00  ·  Bundesliga  ·  Matchday 13  ·  Live on TV", "CRK", "20:00", "0", "", ""}, false, now);
        assertEquals("Borussia Mönchengladbach v Eintracht Frankfurt", other.get(0));
        for (String s : other.subList(1, other.size())) assertTrue(s, NextUpComplication.fits(s));
        java.util.List<String> two = NextUpComplication.faceLines(new String[]{"SPORTS", "Borussia Mönchengladbach v Eintracht Frankfurt", "Sat 5 Dec 20:00", "CRK", "20:00", "0", "", ""}, false, now);
        assertEquals(java.util.Arrays.asList("Borussia Mönchengladbach v Eintracht Frankfurt", "5 Dec 20:00"), two);
    }

    private static String line(boolean countdown, long now, String... p) {
        return NextUpComplication.faceLine(p, countdown, now);
    }


    @Test
    public void testRailValues() {
        long now = 1_000_000_000_000L, h = 3600_000L;
        assertEquals(-1f, RailComplication.value(0, false, 0, now), 0.01);             // nothing coming
        assertEquals(-1f, RailComplication.value(now + 30 * h, false, 0, now), 0.01);  // over a day off
        assertEquals(50f, RailComplication.value(now + 12 * h, false, 0, now), 0.01);  // half way through the last day
        assertEquals(100f, RailComplication.value(now - h, false, 0, now), 0.01);      // started; next check catches up
        assertEquals(100f, RailComplication.value(0, true, 0, now), 0.01);             // live (not a Test)
        assertEquals(103f, RailComplication.value(0, true, 3, now), 0.01);             // a Test's third day
        assertEquals(105f, RailComplication.value(0, true, 9, now), 0.01);             // never past five
    }

    @Test
    public void testStumpsGivesWayWhenPlayIsDue() {
        long now = 1_000_000_000_000L, h = 3600_000L;
        Feed.Item test = new Feed.Item();
        test.sport = Feed.CRICKET;
        test.senior = true;
        test.live = true;
        test.time = now - 27 * h;          // day 1 began 27 h ago
        test.resume = now - 3 * h;         // day 2 was due 3 h ago (the 20 Nov case)
        assertEquals("PLAY", NextUpComplication.label(test, now));
        assertTrue(NextUpComplication.liveNow(test, now));           // so the widget checks every 15 minutes
        test.resume = now + 10 * h;        // overnight at stumps
        assertEquals("STUMPS", NextUpComplication.label(test, now));
        assertFalse(NextUpComplication.liveNow(test, now));          // no need to check every 15 minutes
        test.resume = now + 10 * 60_000L;  // ten minutes before the start
        assertTrue(NextUpComplication.liveNow(test, now));
        test.resume = 0;                   // in play
        assertEquals("LIVE", NextUpComplication.label(test, now));
        assertEquals("NZ 243/5 · Day 2 on", line(false, now, "PLAY", "NZ v IND", "NZ 243/5 (82 ov)", "IND", "LIVE", "0", "2"));
    }

    @Test
    public void testWallpaperForDayMatchesFace() {
        // The face: theme = day % 3 (arsenal, ferrari, space), design = (day % 24) / 3; photo n is for design n - 1.
        assertEquals("ferrari-5.jpg", Wallpapers.nameFor(13));   // 13 % 24 = 13: theme 1, design 4
        assertEquals("arsenal-5.jpg", Wallpapers.nameFor(324));  // 20 Nov: 324 % 24 = 12: theme 0, design 4
        assertEquals("space-8.jpg", Wallpapers.nameFor(23));
        assertEquals("arsenal-1.jpg", Wallpapers.nameFor(24));
        java.util.Set<String> all = new java.util.HashSet<>();
        for (int d = 1; d <= 366; d++) all.add(Wallpapers.nameFor(d));
        assertEquals(24, all.size());
    }

    // ---- Moments (the buzz)

    @Test
    public void testWicketsParse() {
        java.util.Map<String, Integer> w = Moments.wickets("NZ 368/9 (113 ov)  ·  IND 45/2");
        assertEquals(Integer.valueOf(9), w.get("NZ"));
        assertEquals(Integer.valueOf(2), w.get("IND"));
        w = Moments.wickets("IND 410/8 & 22/1 (6 ov)  ·  NZ 243 & 180");
        assertEquals(Integer.valueOf(1), w.get("IND"));   // latest innings only
        assertEquals(Integer.valueOf(10), w.get("NZ"));   // all out
        assertTrue(Moments.wickets("India won toss & fielded").isEmpty());
    }

    private static Feed.Item cricket(boolean live, boolean past, String body) {
        Feed.Item i = new Feed.Item();
        i.sport = Feed.CRICKET; i.senior = true; i.ref = "123/456"; i.head = "NZ v IND";
        i.live = live; i.past = past; i.body = body;
        return i;
    }

    @Test
    public void testMomentsWicketsBothWays() {
        java.util.Map<String, String> seen = new java.util.HashMap<>();
        java.util.List<Feed.Item> l = new java.util.ArrayList<>();
        l.add(cricket(true, false, "NZ 368/8 (110 ov)  ·  IND 0/0"));
        assertTrue("first look: nothing to tell", Moments.diff(l, seen).isEmpty());
        l.set(0, cricket(true, false, "NZ 368/9 (112 ov)  ·  IND 0/0"));
        java.util.List<Moments.Event> e = Moments.diff(l, seen);
        assertEquals(1, e.size());
        assertEquals("good", e.get(0).kind);                 // India took one: two quick taps
        assertEquals("NZ 368/9 · IND 0/0", e.get(0).text);
        assertTrue("same score again: quiet", Moments.diff(l, seen).isEmpty());
        l.set(0, cricket(true, false, "NZ 368/9 (112 ov)  ·  IND 12/1 (4 ov)"));
        e = Moments.diff(l, seen);
        assertEquals(1, e.size());
        assertEquals("bad", e.get(0).kind);                  // India lost one: one long buzz
    }

    @Test
    public void testMomentsFirstWicketOfNewInnings() {
        // 28 Nov: NZ batting overnight, India's innings had no count yet; NZ's last wicket and India's first came
        // in one check. Both must buzz (India's was missed).
        java.util.Map<String, String> seen = new java.util.HashMap<>();
        java.util.List<Feed.Item> l = new java.util.ArrayList<>();
        l.add(cricket(true, false, "NZ 340/9 (110 ov)"));
        assertTrue(Moments.diff(l, seen).isEmpty());
        l.set(0, cricket(true, false, "NZ 356  ·  IND 24/1 (8 ov)"));
        java.util.List<Moments.Event> e = Moments.diff(l, seen);
        assertEquals(2, e.size());
        java.util.Set<String> kinds = new java.util.HashSet<>();
        for (Moments.Event x : e) kinds.add(x.kind);
        assertTrue(kinds.contains("good") && kinds.contains("bad"));
        // a match seen for the first time mid-innings: still quiet
        seen.clear();
        l.set(0, cricket(true, false, "NZ 356  ·  IND 24/1 (8 ov)"));
        assertTrue(Moments.diff(l, seen).isEmpty());
    }

    @Test
    public void testMomentsResultsOnlyOnce() {
        java.util.Map<String, String> seen = new java.util.HashMap<>();
        java.util.List<Feed.Item> l = new java.util.ArrayList<>();
        l.add(cricket(false, true, "India won by 5 wkts"));
        assertTrue("an old result never seen live: quiet", Moments.diff(l, seen).isEmpty());
        seen.clear();
        l.set(0, cricket(true, false, "NZ 200/9  ·  IND 150/5"));
        Moments.diff(l, seen);
        l.set(0, cricket(false, true, "India won by 5 wkts"));
        java.util.List<Moments.Event> e = Moments.diff(l, seen);
        assertEquals(1, e.size());
        assertEquals("result", e.get(0).kind);
        assertTrue("told once", Moments.diff(l, seen).isEmpty());
        // Arsenal: the first result seen is just remembered; a new one is told
        Feed.Item a = new Feed.Item();
        a.sport = Feed.FOOTBALL; a.past = true; a.ref = "e1"; a.head = "Arsenal 1–0 Hull City"; a.body = "Won  ·  Sat 7 Nov";
        java.util.List<Feed.Item> al = new java.util.ArrayList<>();
        al.add(a);
        assertTrue(Moments.diff(al, seen).isEmpty());
        Feed.Item b = new Feed.Item();
        b.sport = Feed.FOOTBALL; b.past = true; b.ref = "e2"; b.head = "Newcastle United 1–2 Arsenal"; b.body = "Won  ·  Today";
        al.set(0, b);
        e = Moments.diff(al, seen);
        assertEquals(1, e.size());
        assertEquals("Won", e.get(0).text);
    }

    // ---- The lap ring

    @Test
    public void testRing() {
        long now = 1_000_000_000_000L, h = 3600_000L;
        Feed.Item up = new Feed.Item();
        up.sport = Feed.FOOTBALL; up.time = now + 12 * h;
        assertEquals(0.5f, Ring.of(up, now).fill, 0.001);
        up.time = now + 30 * h;
        assertNull("more than a day off: no ring", Ring.of(up, now));
        Feed.Item t20 = new Feed.Item();
        t20.sport = Feed.CRICKET; t20.live = true; t20.time = now - h; t20.end = t20.time + 4 * h; t20.competition = "T20";
        t20.body = "IND 120/3 (10 ov)";
        assertEquals(0.5f, Ring.of(t20, now).fill, 0.001);
        t20.competition = "ODI"; t20.end = t20.time + 9 * h; t20.body = "IND 120/3 (25 ov)";
        assertEquals(0.5f, Ring.of(t20, now).fill, 0.001);
        Feed.Item test = new Feed.Item();
        test.sport = Feed.CRICKET; test.live = true; test.time = now - 24 * h; test.end = test.time + 5 * 24 * h; test.day = 2;
        Ring r = Ring.of(test, now);
        assertEquals(5, r.segments);
        assertEquals(0.2f, r.fill, 0.001);                    // day 2 just begun: one day of five done
        Feed.Item ars = new Feed.Item();
        ars.sport = Feed.FOOTBALL; ars.live = true; ars.time = now - (long) (52.5 * 60_000L);
        assertEquals(0.5f, Ring.of(ars, now).fill, 0.001);
        Feed.Item done = new Feed.Item();
        done.past = true;
        assertNull(Ring.of(done, now));
        assertEquals(17f + 4f / 6, Ring.overs("NZ 243  ·  IND 120/3 (17.4 ov)"), 0.001);
    }

    // ---- The F1 weekend and the grid strip

    @Test
    public void testWeekend() {
        long h = 3600_000L, t = 1_000_000_000_000L;
        java.util.List<Weekend.Station> st = Weekend.parse("FP1=" + t + ",FP2=" + (t + 4 * h) + ",Quali=" + (t + 24 * h) + ",Race=" + (t + 48 * h));
        assertEquals(4, st.size());
        assertEquals(0, Weekend.current(st, t - h));                 // before FP1: FP1 is next
        assertTrue(Weekend.onNow(st.get(0), t + h / 2));             // FP1 on now
        assertEquals(1, Weekend.current(st, t + 2 * h));             // after FP1: FP2 next
        assertEquals(3, Weekend.current(st, t + 49 * h));            // the race on now
        assertEquals(4, Weekend.current(st, t + 51 * h));            // weekend over
        assertEquals("Quali", Weekend.shortName("Qualifying"));
        assertTrue(Weekend.parse(null).isEmpty());
        java.util.Map<String, Integer> f = Visuals.ferraris("Podium NOR VER HAD  ·  Ferrari LEC P8, HAM P9");
        assertEquals(Integer.valueOf(8), f.get("LEC"));
        assertEquals(Integer.valueOf(9), f.get("HAM"));
        assertTrue(Visuals.ferraris("Podium NOR VER HAD").isEmpty());
    }

    @Test
    public void testWallpaperSetIsNewer() {
        assertTrue(Wallpapers.isNewer("2026-12", 1, "2026-11", 2));   // a new month
        assertTrue(Wallpapers.isNewer("2026-11", 2, "2026-11", 1));   // the same month, prepared again
        assertFalse(Wallpapers.isNewer("2026-11", 2, "2026-11", 2));  // already have it
        assertFalse(Wallpapers.isNewer("2026-10", 9, "2026-11", 1));  // an older month
        assertTrue(Wallpapers.isNewer("2026-11", 1, "", 1));          // nothing yet
    }

    @Test
    public void testUpcomingMatchTakesPrecedenceOverStumps() {
        long now = 1_000_000_000_000L, h = 3600_000L;
        List<Feed.Item> items = new ArrayList<>();

        // Cricket at stumps (Day 3 ended, Day 4 resumes in 6 hours)
        Feed.Item cricket = new Feed.Item();
        cricket.sport = Feed.CRICKET;
        cricket.senior = true;
        cricket.live = true;
        cricket.time = now - 48 * h;
        cricket.resume = now + 6 * h;
        cricket.head = "NZ v IND";
        cricket.body = "NZ 368  ·  IND 486/4 (125 ov)";
        items.add(cricket);

        // Arsenal playing in 2 hours
        Feed.Item arsenal = new Feed.Item();
        arsenal.sport = Feed.FOOTBALL;
        arsenal.time = now + 2 * h;
        arsenal.head = "Newcastle United v Arsenal";
        arsenal.body = "Today 23:00  ·  Premier League";
        items.add(arsenal);

        // Headline must pick Arsenal because cricket is at stumps and Arsenal plays sooner!
        Feed.Item picked = Feed.headline(items, now);
        assertNotNull(picked);
        assertEquals(Feed.FOOTBALL, picked.sport);
        assertEquals("Newcastle United v Arsenal", picked.head);
    }

    @Test
    public void testInPlayCricketTakesPrecedenceOverUpcomingMatch() {
        long now = 1_000_000_000_000L, h = 3600_000L;
        List<Feed.Item> items = new ArrayList<>();

        Feed.Item cricket = new Feed.Item();
        cricket.sport = Feed.CRICKET;
        cricket.senior = true;
        cricket.live = true;
        cricket.time = now - 48 * h;
        cricket.resume = 0; // actively in play
        cricket.head = "NZ v IND";
        items.add(cricket);

        Feed.Item arsenal = new Feed.Item();
        arsenal.sport = Feed.FOOTBALL;
        arsenal.time = now + 2 * h;
        arsenal.head = "Newcastle United v Arsenal";
        items.add(arsenal);

        Feed.Item picked = Feed.headline(items, now);
        assertNotNull(picked);
        assertEquals(Feed.CRICKET, picked.sport);
        assertEquals("NZ v IND", picked.head);
    }

    @Test
    public void testStumpsPickedWhenNoSoonerUpcomingMatch() {
        long now = 1_000_000_000_000L, h = 3600_000L;
        List<Feed.Item> items = new ArrayList<>();

        Feed.Item cricket = new Feed.Item();
        cricket.sport = Feed.CRICKET;
        cricket.senior = true;
        cricket.live = true;
        cricket.time = now - 48 * h;
        cricket.resume = now + 6 * h;
        cricket.head = "NZ v IND";
        items.add(cricket);

        Feed.Item arsenal = new Feed.Item();
        arsenal.sport = Feed.FOOTBALL;
        arsenal.time = now + 30 * h; // 30 hours away (not in next 24h)
        arsenal.head = "Newcastle United v Arsenal";
        items.add(arsenal);

        Feed.Item picked = Feed.headline(items, now);
        assertNotNull(picked);
        assertEquals(Feed.CRICKET, picked.sport);
        assertEquals("NZ v IND", picked.head);
    }

    // ---- Live mode (v1.9)

    private static String football(String state, String detail, String hs, String as) {
        return "{\"events\":[{\"id\":\"9\",\"competitions\":[{\"status\":{\"type\":{\"state\":\"" + state
                + "\",\"shortDetail\":\"" + detail + "\"}},\"competitors\":["
                + "{\"homeAway\":\"home\",\"score\":\"" + hs + "\",\"team\":{\"abbreviation\":\"ARS\"}},"
                + "{\"homeAway\":\"away\",\"score\":\"" + as + "\",\"team\":{\"abbreviation\":\"MNC\"}}]}]}]}";
    }

    @Test
    public void testArsenalLiveScore() throws Exception {
        Feed.Item it = new Feed.Item();
        it.sport = Feed.FOOTBALL; it.live = true; it.time = System.currentTimeMillis();
        Feed.applyFootballScore(football("in", "67'", "1", "0"), "9", it);
        assertTrue(it.live);
        assertEquals("ARS 1–0 MNC  ·  67'", it.body);
        assertEquals("1-0", it.shortText);
        Feed.applyFootballScore(football("post", "FT", "2", "1"), "9", it);
        assertFalse(it.live);
        assertTrue(it.past);
        assertEquals("ARS 2–1 MNC", it.head);
        assertEquals("W 2-1", it.shortText);
    }

    @Test
    public void testF1Order() throws Exception {
        String json = "{\"events\":[{\"competitions\":["
                + "{\"type\":{\"abbreviation\":\"Qual\"},\"status\":{\"type\":{\"state\":\"post\"}}},"
                + "{\"type\":{\"abbreviation\":\"Race\"},\"status\":{\"period\":23,\"type\":{\"state\":\"in\"}},\"competitors\":["
                + "{\"order\":1,\"athlete\":{\"displayName\":\"Max Verstappen\"}},"
                + "{\"order\":2,\"athlete\":{\"displayName\":\"Charles Leclerc\"}},"
                + "{\"order\":7,\"athlete\":{\"displayName\":\"Lewis Hamilton\"}}]}]}]}";
        Feed.Item it = new Feed.Item();
        it.sport = Feed.F1; it.live = true; it.body = "Race on now";
        Feed.applyF1Order(json, it);
        assertEquals("Lap 23  ·  VER leads  ·  LEC P2 HAM P7", it.body);
        assertEquals("LEC P2", it.shortText);
    }

    @Test
    public void testLiveModeDue() {
        long now = System.currentTimeMillis();
        Feed.Item ars = new Feed.Item();
        ars.sport = Feed.FOOTBALL; ars.live = true; ars.time = now - 600_000L;
        Feed.Item f1 = new Feed.Item();
        f1.sport = Feed.F1; f1.time = now + 5 * 3600_000L;
        List<Feed.Item> all = new ArrayList<>();
        all.add(ars); all.add(f1);
        assertEquals(java.util.Collections.singleton(Feed.FOOTBALL), LiveMode.due(all, now));
        assertSame(f1, LiveMode.soonest(all, now));
    }

    @Test
    public void testLiveModeNight() {
        java.time.ZoneId z = java.time.ZoneId.systemDefault();
        long at23 = java.time.LocalDate.of(2026, 11, 27).atTime(23, 30).atZone(z).toInstant().toEpochMilli();
        long at6 = java.time.LocalDate.of(2026, 11, 27).atTime(6, 59).atZone(z).toInstant().toEpochMilli();
        long at7 = java.time.LocalDate.of(2026, 11, 27).atTime(7, 0).atZone(z).toInstant().toEpochMilli();
        assertTrue(LiveMode.night(at23));
        assertTrue(LiveMode.night(at6));
        assertFalse(LiveMode.night(at7));
    }

    @Test
    public void testLiveModeStumpsIsNotDue() {
        long now = System.currentTimeMillis();
        Feed.Item test = new Feed.Item();
        test.sport = Feed.CRICKET; test.senior = true; test.live = true;
        test.time = now - 30 * 3600_000L; test.resume = now + 10 * 3600_000L;   // at stumps, next day in 10 h
        List<Feed.Item> all = new ArrayList<>();
        all.add(test);
        assertTrue(LiveMode.due(all, now).isEmpty());          // no fetching overnight
        assertSame(test, LiveMode.soonest(all, now));           // waits for the next day's start
    }

    @Test
    public void testIplIsAFavourite() throws Exception {
        String json = "{\"sports\":[{\"leagues\":[{\"id\":\"8048\",\"name\":\"Indian Premier League\",\"events\":[{"
                + "\"id\":\"77\",\"date\":\"2027-04-10T14:00Z\",\"shortName\":\"CSK v MI\",\"status\":\"in\","
                + "\"class\":{\"eventType\":\"T20\"},\"competitors\":["
                + "{\"displayName\":\"Chennai Super Kings\",\"abbreviation\":\"CSK\",\"score\":\"182/6\"},"
                + "{\"displayName\":\"Mumbai Indians\",\"abbreviation\":\"MI\",\"score\":\"95/3 (11.2/20 ov)\"}]}]}]}]}";
        List<Feed.Item> out = new ArrayList<>();
        Feed.parseCricket(json, out);
        assertEquals(1, out.size());
        Feed.Item it = out.get(0);
        assertTrue(it.live);
        assertTrue(it.senior);
        assertEquals("IPL", it.tag);
        assertEquals("IPL", it.shortTitle);
        assertEquals("CSK v MI", it.head);
        assertEquals(1, Feed.favourites(out).size());
        // Not "other scores", and no buzz for each IPL wicket (results only).
        List<Feed.Item> other = new ArrayList<>();
        Feed.parseOtherCricket(json, other);
        assertTrue(other.isEmpty());
        java.util.Map<String, String> seen = new java.util.HashMap<>();
        Moments.diff(out, seen);
        it.body = "CSK 182/6  ·  MI 99/4 (12 ov)";
        assertTrue(Moments.diff(out, seen).isEmpty());
    }

    @Test
    public void testBatteryRate() {
        long h = 3600_000L;
        assertEquals(4.0, BatteryGuard.rate(80, 72, 2 * h, 0), 0.001);    // 8% in 2 h
        assertEquals(0.0, BatteryGuard.rate(80, 80, 2 * h, 0), 0.001);
        assertEquals(0.0, BatteryGuard.rate(80, 85, 2 * h, 0), 0.001);    // charged up: no drain
        assertEquals(0.0, BatteryGuard.rate(80, 70, 5 * 60_000L, 0), 0.001); // too short to say
    }
}
