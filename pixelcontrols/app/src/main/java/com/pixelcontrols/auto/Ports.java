package com.pixelcontrols.auto;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The car USB ports Pixel Controls knows, per car (2026-11-26: the user plugs into the car and other cars, and wanted
 * to see, rename and flip each saved answer, e.g. after tapping "charging" by mistake).
 *
 * The phone can't see which physical socket it's in: a port is recognised by what it looks like (data link, the
 * charger's max current and voltage: Car.portKey) plus the car it was learned in (the car's Bluetooth name). A port
 * the user set by hand ("you chose") always wins; one learned because wired Android Auto started on it can be flipped
 * too. Stored as JSON in the "car" preferences; the old aa_ports/charge_ports lists are moved over once.
 */
public final class Ports {
    private Ports() {}

    public static final String CHOSEN = "you chose", STARTED = "Android Auto started on it", DETECTED = "the car confirmed it",
            EARLIER = "saved earlier";

    public static final class Entry {
        public String key, car, name, how;
        public boolean aa;
        public long learned, seen;

        JSONObject json() throws Exception {
            return new JSONObject().put("key", key).put("car", car == null ? "" : car).put("name", name).put("how", how)
                    .put("aa", aa).put("learned", learned).put("seen", seen);
        }

        static Entry of(JSONObject o) {
            Entry e = new Entry();
            e.key = o.optString("key");
            e.car = o.optString("car", "");
            if (e.car.isEmpty()) e.car = null;
            e.name = o.optString("name", "Port");
            e.how = o.optString("how", EARLIER);
            e.aa = o.optBoolean("aa");
            e.learned = o.optLong("learned");
            e.seen = o.optLong("seen");
            return e;
        }

        public boolean chosen() { return CHOSEN.equals(how); }
    }

    /** The car the phone is in now (its Bluetooth name while connected), else null. */
    public static String currentCar(Context c) {
        return CarService.running ? Car.prefs(c).getString("car", null) : null;
    }

    public static synchronized List<Entry> all(Context c) {
        migrate(c);
        List<Entry> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Car.prefs(c).getString("ports", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(Entry.of(a.getJSONObject(i)));
        } catch (Exception ignored) { }
        return out;
    }

    static synchronized void save(Context c, List<Entry> list) {
        JSONArray a = new JSONArray();
        try { for (Entry e : list) a.put(e.json()); } catch (Exception ignored) { }
        Car.prefs(c).edit().putString("ports", a.toString()).apply();
    }

    /** Old builds kept two plain lists: move them over once (car unknown). */
    private static void migrate(Context c) {
        android.content.SharedPreferences p = Car.prefs(c);
        if (p.contains("ports")) return;
        JSONArray a = new JSONArray();
        int n = 1;
        try {
            for (String which : new String[]{"aa_ports", "charge_ports"}) {
                for (String k : p.getStringSet(which, new java.util.HashSet<>())) {
                    Entry e = new Entry();
                    e.key = k; e.car = null; e.name = "Port " + n++; e.how = EARLIER; e.aa = which.equals("aa_ports");
                    a.put(e.json());
                }
            }
        } catch (Exception ignored) { }
        p.edit().putString("ports", a.toString()).remove("aa_ports").remove("charge_ports").apply();
    }

    /** The saved entry for this port: this car's first, then one whose car isn't known. Not in a car: only ports
     *  saved without a car (another car's port must never match a computer or a home charger that looks the same). */
    public static Entry find(Context c, String key, String car) {
        Entry loose = null;
        for (Entry e : all(c)) {
            if (!e.key.equals(key)) continue;
            if (car != null && car.equals(e.car)) return e;
            if (e.car == null) { if (loose == null) loose = e; }
        }
        return loose;
    }

    /** Saves (or changes) the answer for this port in the current car. */
    public static Entry learn(Context c, String key, boolean aa, String how) {
        String car = currentCar(c);
        List<Entry> list = all(c);
        Entry e = null;
        for (Entry x : list) if (x.key.equals(key) && (car == null ? x.car == null : car.equals(x.car))) e = x;
        if (e == null) {
            for (Entry x : list) if (x.key.equals(key) && x.car == null && car != null) { e = x; e.car = car; }   // claim an old one
        }
        long now = System.currentTimeMillis();
        if (e == null) {
            e = new Entry();
            e.key = key; e.car = car; e.learned = now;
            int n = 1;
            for (Entry x : list) if (same(x.car, car)) n++;
            e.name = "Port " + n;
            list.add(e);
        } else if (!CHOSEN.equals(how) && e.chosen() && e.aa != aa) {
            Car.log(c, "kept your choice for " + e.name + " (" + (e.aa ? "Android Auto" : "charging") + ")");
            return e;   // something automatic never overrides the user's own answer
        }
        e.aa = aa;
        e.how = how;
        e.seen = now;
        save(c, list);
        Car.log(c, "port " + e.name + " (" + key + ", " + (car == null ? "no car" : car) + ") = "
                + (aa ? "Android Auto" : "charging only") + " · " + how);
        return e;
    }

    /** Last used: updated when the phone is plugged into a known port. */
    public static void touch(Context c, String key) {
        String car = currentCar(c);
        List<Entry> list = all(c);
        for (Entry e : list) if (e.key.equals(key) && (same(e.car, car) || e.car == null)) { e.seen = System.currentTimeMillis(); save(c, list); return; }
    }

    /** Edits from the Car ports page: flip, rename, forget (matched by key + car). */
    public static void set(Context c, Entry target, boolean aa) { edit(c, target, e -> { e.aa = aa; e.how = CHOSEN; }); }

    public static void rename(Context c, Entry target, String name) { edit(c, target, e -> e.name = name); }

    public static void forget(Context c, Entry target) {
        List<Entry> list = all(c);
        list.removeIf(e -> e.key.equals(target.key) && same(e.car, target.car));
        save(c, list);
        Car.log(c, "forgot port " + target.name);
    }

    /** Every saved port of one car (tests: the simulated car leaves nothing behind). */
    public static void forgetCar(Context c, String car) {
        List<Entry> list = all(c);
        if (list.removeIf(e -> same(e.car, car))) save(c, list);
    }

    public static void forgetAll(Context c) {
        save(c, new ArrayList<>());
        Car.log(c, "forgot all car ports");
    }

    private interface Change { void apply(Entry e); }

    private static void edit(Context c, Entry target, Change ch) {
        List<Entry> list = all(c);
        for (Entry e : list) if (e.key.equals(target.key) && same(e.car, target.car)) { ch.apply(e); Car.log(c, "port " + e.name + " changed: " + (e.aa ? "Android Auto" : "charging only")); }
        save(c, list);
    }

    static boolean same(String a, String b) { return a == null ? b == null : a.equals(b); }

    /** "data:1500mA:5000mV" -> "Data port · 1.5 A · 5 V". */
    public static String describe(String key) {
        try {
            String[] p = key.split(":");
            StringBuilder b = new StringBuilder(p[0].equals("data") ? "Data port" : "Power only");
            int ma = Integer.parseInt(p[1].replace("mA", "")), mv = Integer.parseInt(p[2].replace("mV", ""));
            if (ma > 0) b.append(" · ").append(String.format(Locale.US, ma % 1000 == 0 ? "%.0f A" : "%.1f A", ma / 1000.0));
            if (mv > 0) b.append(" · ").append(String.format(Locale.US, mv % 1000 == 0 ? "%.0f V" : "%.1f V", mv / 1000.0));
            return b.toString();
        } catch (Exception e) {
            return key;
        }
    }
}
