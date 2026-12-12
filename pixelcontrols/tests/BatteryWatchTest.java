package com.pixelcontrols.battery;

import java.util.*;

/** Battery watch decisions (BatteryWatch.pick / backgroundRun), plain Java. See tests/run_java_tests.sh */
public class BatteryWatchTest {
    static int pass, fail;
    static void eq(Object got, Object want, String what) {
        if (Objects.equals(got, want)) { pass++; System.out.println("  PASS  " + what); }
        else { fail++; System.out.println("  FAIL  " + what + " (got " + got + ", want " + want + ")"); }
    }
    static BatteryWatch.Usage u(String p, long minutes, long mb) {
        BatteryWatch.Usage x = new BatteryWatch.Usage(p); x.bgRunMs = minutes * 60_000L; x.bgBytes = mb * 1_000_000L; x.bgNow = true; return x;
    }
    static List<String> names(List<BatteryWatch.Usage> l) { List<String> o = new ArrayList<>(); for (BatteryWatch.Usage x : l) o.add(x.pkg); return o; }
    public static void main(String[] a) {
        List<BatteryWatch.Usage> all = Arrays.asList(u("truecaller", 45, 2), u("spotify", 31, 0), u("x", 5, 120),
                u("gmail", 10, 3), u("maps", 29, 49), u("insta", 90, 0));
        eq(names(BatteryWatch.pick(all, new HashSet<>(), new HashSet<>(), 0)), Arrays.asList("insta", "truecaller", "spotify"),
                "over 30 min or 50 MB, worst first, at most 3 a day");
        eq(names(BatteryWatch.pick(all, new HashSet<>(Collections.singletonList("insta")), new HashSet<>(), 0)),
                Arrays.asList("truecaller", "spotify", "x"), "an app marked fine is never reported");
        eq(names(BatteryWatch.pick(all, new HashSet<>(), new HashSet<>(Arrays.asList("insta", "truecaller")), 2)),
                Arrays.asList("spotify"), "one per app a day; the daily cap counts what was already sent");
        eq(BatteryWatch.pick(all, new HashSet<>(), new HashSet<>(), 3).size(), 0, "3 sent today: nothing more");
        eq(names(BatteryWatch.pick(Arrays.asList(u("com.example.work", 240, 500)),
                new HashSet<>(Arrays.asList("com.example.work")), new HashSet<>(), 0)).size(), 0,
                "an exempt app (e.g. a work app) is never reported");
        eq(names(BatteryWatch.pick(Arrays.asList(u("maps", 29, 49)), new HashSet<>(), new HashSet<>(), 0)).size(), 0,
                "just under both thresholds: nothing");

        long t0 = 1_000_000_000L, m = 60_000L;
        List<Object[]> ev = new ArrayList<>();
        ev.add(new Object[]{19, "music", t0});            // service starts
        ev.add(new Object[]{1, "music", t0 + 10 * m});    // its screen shown 10 min later
        ev.add(new Object[]{2, "music", t0 + 20 * m});    // left after 10 min
        ev.add(new Object[]{20, "music", t0 + 50 * m});   // service stops
        ev.add(new Object[]{19, "sync", t0 + 30 * m});    // still running at the end
        Map<String, BatteryWatch.Run> bg = BatteryWatch.backgroundRun(ev, t0, t0 + 60 * m);
        eq(bg.get("music").ms / m, 40L, "service time minus on-screen time (50 - 10 min)");
        eq(bg.get("music").now, false, "a stopped service is not running now");
        eq((bg.get("music").to - t0) / m, 50L, "the run's end time is when the service stopped");
        eq(bg.get("sync").ms / m, 30L, "a service still running counts up to now");
        eq(bg.get("sync").now, true, "and is marked running now");

        BatteryWatch.Usage done = u("velvet", 31, 0); done.bgNow = false;
        eq(BatteryWatch.pick(Arrays.asList(done), new HashSet<>(), new HashSet<>(), 0).size(), 0,
                "31 min that already ended (Velvet 11:33-12:04, checked 12:38): not reported");
        BatteryWatch.Usage dataDone = u("x", 0, 80); dataDone.bgNow = false;
        eq(BatteryWatch.pick(Arrays.asList(dataDone), new HashSet<>(), new HashSet<>(), 0).size(), 1,
                "50+ MB of background data is still reported");

        // Velvet's real day: car (Android Auto) 11:32:23-12:01:15, its service 11:33:07-12:04:16.
        List<Object[]> car = new ArrayList<>();
        long c0 = t0;   // 11:30
        car.add(new Object[]{BatteryWatch.CAR_ON, "", c0 + 2 * m});
        car.add(new Object[]{19, "velvet", c0 + 3 * m});
        car.add(new Object[]{BatteryWatch.CAR_OFF, "", c0 + 31 * m});
        car.add(new Object[]{20, "velvet", c0 + 34 * m});
        Map<String, BatteryWatch.Run> v = BatteryWatch.backgroundRun(car, c0, c0 + 68 * m);
        eq(v.get("velvet").ms / m, 3L, "time in the car doesn't count: only the 3 min after the drive");
        List<Object[]> car2 = new ArrayList<>();
        car2.add(new Object[]{19, "nav", c0});
        car2.add(new Object[]{BatteryWatch.CAR_ON, "", c0 + 10 * m});
        Map<String, BatteryWatch.Run> v2 = BatteryWatch.backgroundRun(car2, c0, c0 + 60 * m);
        eq(v2.get("nav").ms / m, 10L, "background before the drive counts, the drive itself doesn't");
        eq(v2.get("nav").now, false, "still in the car: not counted as running in the background now");
        System.out.println("battery watch: " + pass + " passed, " + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }
}
