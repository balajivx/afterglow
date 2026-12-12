package com.pixelcontrols.bank;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.Signature;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The Bank mode picker's entries: installed apps (not system), related ones as one entry. Related = same developer
 * signing key AND same package family (first 3 parts, e.g. me.aap.fermatamod.*), so 3 versions of Fermata are one tick
 * while Facebook and Messenger (com.facebook only) stay separate.
 */
public final class AppGroups {
    private AppGroups() {}

    public static final class Group {
        public final List<String> pkgs = new ArrayList<>();
        public String label;
        boolean reads, sideloaded;

        public boolean anyIn(Collection<String> set) { for (String p : pkgs) if (set.contains(p)) return true; return false; }
        public int rank() { return reads ? 0 : sideloaded ? 1 : 2; }

        public String describe() {
            String tag = reads && sideloaded ? "screen reading, sideloaded" : reads ? "screen reading" : sideloaded ? "sideloaded" : "";
            String n = pkgs.size() > 1 ? pkgs.size() + " apps" : "";
            String extra = tag.isEmpty() ? n : n.isEmpty() ? tag : n + ", " + tag;
            return extra.isEmpty() ? label : label + "  (" + extra + ")";
        }
    }

    /** Family key: first 3 parts of the package name ("me.aap.fermatamod"); shorter names stay as they are. */
    static String family(String pkg) {
        String[] p = pkg.split("\\.");
        return p.length <= 3 ? pkg : p[0] + "." + p[1] + "." + p[2];
    }

    public static List<Group> build(Context c) {
        PackageManager pm = c.getPackageManager();
        Set<String> a11y = new HashSet<>();
        for (ResolveInfo ri : pm.queryIntentServices(new Intent("android.accessibilityservice.AccessibilityService"), 0)) {
            a11y.add(ri.serviceInfo.packageName);
        }
        Map<String, Group> byKey = new LinkedHashMap<>();
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0 || ai.packageName.equals(c.getPackageName())) continue;
            String key = family(ai.packageName) + "|" + signer(pm, ai.packageName);
            Group g = byKey.get(key);
            if (g == null) byKey.put(key, g = new Group());
            g.pkgs.add(ai.packageName);
            String label = String.valueOf(pm.getApplicationLabel(ai));
            if (g.label == null || label.length() < g.label.length()) g.label = label;   // shortest name of the family
            g.reads |= a11y.contains(ai.packageName);
            String installer = null;
            try { installer = pm.getInstallerPackageName(ai.packageName); } catch (Exception ignored) { }
            g.sideloaded |= !"com.android.vending".equals(installer);
        }
        // Same package family but a different signing key (one of the 3 Fermata apps): still one entry when their names
        // share a distinctive word ("Xtream"). Facebook / Messenger don't share a family, so they never meet here.
        List<String> keys = new ArrayList<>(byKey.keySet());
        for (int i = 0; i < keys.size(); i++) {
            Group a = byKey.get(keys.get(i));
            if (a == null) continue;
            for (int j = i + 1; j < keys.size(); j++) {
                Group b = byKey.get(keys.get(j));
                if (b == null) continue;
                String fa = keys.get(i).split("\\|")[0], fb = keys.get(j).split("\\|")[0];
                if (!fa.equals(fb) || !shareWord(pm, a, b)) continue;
                a.pkgs.addAll(b.pkgs);
                a.reads |= b.reads;
                a.sideloaded |= b.sideloaded;
                byKey.remove(keys.get(j));
            }
        }
        // Families whose names differ ("Xtream Player", "Fermata Xtream"): name them after all members.
        for (Group g : byKey.values()) {
            if (g.pkgs.size() < 2) continue;
            Set<String> names = new java.util.LinkedHashSet<>();
            for (String p : g.pkgs) names.add(label(pm, p));
            if (names.size() > 1) g.label = String.join(" / ", names);
        }
        return new ArrayList<>(byKey.values());
    }

    private static final Set<String> COMMON = new HashSet<>(java.util.Arrays.asList(
            "app", "apps", "the", "for", "lite", "pro", "free", "mobile", "android", "player", "tv", "plus", "go"));

    static boolean shareWord(PackageManager pm, Group a, Group b) {
        Set<String> wa = words(pm, a);
        for (String w : words(pm, b)) if (wa.contains(w)) return true;
        return false;
    }

    static Set<String> words(PackageManager pm, Group g) {
        Set<String> w = new HashSet<>();
        for (String p : g.pkgs) {
            for (String x : label(pm, p).toLowerCase(java.util.Locale.ROOT).split("[^a-z0-9]+")) {
                if (x.length() >= 4 && !COMMON.contains(x)) w.add(x);
            }
        }
        return w;
    }

    /** Chosen packages as the picker shows them: one name per family ("Fermata Xtream / Xtream Player"). */
    public static List<String> names(Context c, Collection<String> pkgs) {
        PackageManager pm = c.getPackageManager();
        Map<String, Set<String>> fam = new LinkedHashMap<>();
        for (String p : pkgs) {
            Set<String> n = fam.get(family(p));
            if (n == null) fam.put(family(p), n = new java.util.LinkedHashSet<>());
            String l = label(pm, p);
            n.add(l.equals(p) ? BankMode.prefs(c).getString("label_" + p, p) : l);   // put away: the saved name
        }
        List<String> out = new ArrayList<>();
        for (Set<String> n : fam.values()) out.add(String.join(" / ", n));
        return out;
    }

    static String label(PackageManager pm, String pkg) {
        try { return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0))); } catch (Exception e) { return pkg; }
    }

    static String signer(PackageManager pm, String pkg) {
        try {
            PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
            Signature[] s = pi.signingInfo == null ? null : pi.signingInfo.getApkContentsSigners();
            if (s == null || s.length == 0) return "";
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s[0].toByteArray());
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 6; i++) b.append(String.format("%02x", d[i]));
            return b.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
