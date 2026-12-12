package com.balaji.tidy;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.provider.Settings;
import android.text.format.Formatter;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tidy: the clean-up, done by hand with a guide. A summary card on top (free space, caches, unused apps, things to
 * fix) and five tabs: Unused (uninstall one or several), Battery (data hogs, apps running in the background),
 * Storage (all caches in one go, WhatsApp/Telegram media, leftover files), Security, Health (your settings checked).
 * Buttons open the exact Settings page or Android's own uninstall/clear prompt; files are deleted only after a
 * confirm. "Keep" hides an app you want as it is. Rescans whenever you come back.
 */
public class MainActivity extends Activity {
    private static final int BG = 0xFF0E1114, CARD = 0xFF171C21, CARD2 = 0xFF1F262C, LINE = 0xFF2A323A, TEXT = 0xFFF2F4F5,
            DIM = 0xFF96A1AB, ACCENT = 0xFF3DDBB5, WARN = 0xFFFFB547, BAD = 0xFFFF6B6B, OK = 0xFF6BD98C;
    private static final String[] TABS = {"Unused", "Battery", "Storage", "Security", "Health"};
    private static final long MONTH = 30 * Scan.DAY;
    private static final int REQ_CLEAR = 1, REQ_UNINSTALL = 2;

    private LinearLayout list, tabs, hero, selectBar;
    private ScrollView scroll;
    private TextView selectLabel;
    private Scan scan;
    private Junk junk;
    private ChatMedia chats;
    private List<Hogs.Hog> hogs = new ArrayList<>();
    private List<Checks.Check> checks = new ArrayList<>();
    private int tab;
    private SharedPreferences prefs;
    private boolean selecting;
    private final Set<String> selected = new HashSet<>();
    private final List<String> uninstallQueue = new ArrayList<>();
    private final Map<String, Drawable> icons = new HashMap<>();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("tidy", MODE_PRIVATE);
        tab = prefs.getInt("tab", 0);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(24), dp(16), 0);

        TextView title = text("Tidy", 30, TEXT, true);
        root.addView(title);
        TextView sub = text("Clean up, save battery, speed up", 14, DIM, false);
        sub.setPadding(0, 0, 0, dp(14));
        root.addView(sub);

        hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        root.addView(hero);

        tabs = new LinearLayout(this);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
        tl.topMargin = dp(14);
        root.addView(tabs, tl);

        scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(10), 0, dp(96));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        frame.addView(root);

        // Uninstall several: the bar at the bottom while selecting
        selectBar = new LinearLayout(this);
        selectBar.setGravity(Gravity.CENTER_VERTICAL);
        selectBar.setPadding(dp(16), dp(12), dp(16), dp(12));
        selectBar.setBackground(round(CARD2, 22));
        selectLabel = text("", 15, TEXT, true);
        selectBar.addView(selectLabel, new LinearLayout.LayoutParams(0, -2, 1));
        selectBar.addView(pill("Cancel", DIM, false, () -> { selecting = false; selected.clear(); show(); }));
        selectBar.addView(pill("Uninstall", BAD, true, this::uninstallSelected));
        FrameLayout.LayoutParams bar = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        bar.setMargins(dp(12), 0, dp(12), dp(16));
        selectBar.setVisibility(View.GONE);
        frame.addView(selectBar, bar);
        setContentView(frame);
        hero.addView(text("Looking at your phone…", 14, DIM, false));
    }

    @Override
    protected void onResume() {
        super.onResume();
        new Thread(() -> {
            Scan s = Scan.run(this);
            Junk j = Junk.run();
            ChatMedia m = ChatMedia.run();
            List<Hogs.Hog> h = Hogs.run(this);
            List<Checks.Check> c = Checks.run(this, s);
            runOnUiThread(() -> {
                scan = s; junk = j; chats = m; hogs = h; checks = c;
                show();
            });
        }).start();
    }

    // ---- Layout: summary, tabs, the tab's content

    private void show() {
        if (scan == null) return;
        List<Scan.App> unused = unused(), background = background();
        long caches = 0;
        for (Scan.App a : scan.apps) caches += a.cacheBytes;
        int fix = Checks.toFix(checks);

        hero.removeAllViews();
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(round(CARD, 20));
        LinearLayout tiles = new LinearLayout(this);
        tiles.addView(tile(size(scan.freeBytes), "free"), weight());
        tiles.addView(tile(size(caches), "caches"), weight());
        tiles.addView(tile(String.valueOf(unused.size()), "unused apps"), weight());
        tiles.addView(tile(String.valueOf(fix), fix == 1 ? "thing to fix" : "things to fix", fix > 0 ? WARN : OK), weight());
        card.addView(tiles);
        LinearLayout actions = new LinearLayout(this);
        actions.setPadding(0, dp(12), 0, 0);
        actions.addView(pill("Clear cache · " + size(caches), ACCENT, true, this::clearCaches));
        card.addView(actions);
        hero.addView(card);

        drawTabs(new int[]{unused.size(), background.size() + hogs.size(), -1, security().size(), fix});
        list.removeAllViews();
        if (!scan.usageAccess) {
            card("Allow usage access first", "Tidy needs it to see which apps you use, how much space they take and "
                    + "what runs in the background. Find Tidy in the list and turn it on.", WARN, "Open usage access",
                    () -> open(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        }
        switch (tab) {
            case 0: unusedTab(unused); break;
            case 1: batteryTab(background); break;
            case 2: storageTab(caches); break;
            case 3: securityTab(); break;
            default: healthTab();
        }
        selectBar.setVisibility(tab == 0 && selecting ? View.VISIBLE : View.GONE);
        selectLabel.setText(selected.size() + " selected");
    }

    /** Five equal tabs that always fit: the name, and a small count underneath when there's something in it. */
    private void drawTabs(int[] counts) {
        tabs.removeAllViews();
        tabs.setBackground(round(CARD, 22));
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        for (int i = 0; i < TABS.length; i++) {
            final int t = i;
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.VERTICAL);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(0, dp(7), 0, dp(7));
            boolean on = i == tab;
            if (on) chip.setBackground(round(ACCENT, 18));
            TextView name = text(TABS[i], 13, on ? BG : TEXT, true);
            name.setGravity(Gravity.CENTER);
            name.setSingleLine(true);
            chip.addView(name);
            TextView count = text(counts[i] > 0 ? String.valueOf(counts[i]) : " ", 11, on ? BG : (i == 4 && counts[i] > 0 ? WARN : DIM), false);
            count.setGravity(Gravity.CENTER);
            chip.addView(count);
            chip.setOnClickListener(v -> {
                tab = t;
                selecting = false;
                selected.clear();
                prefs.edit().putInt("tab", t).apply();
                show();
                scroll.scrollTo(0, 0);   // each tab starts at its top
            });
            tabs.addView(chip, new LinearLayout.LayoutParams(0, -2, 1));
        }
    }

    // ---- Unused

    private List<Scan.App> unused() {
        Set<String> keep = keep();
        long now = System.currentTimeMillis();
        List<Scan.App> out = new ArrayList<>();
        for (Scan.App a : scan.apps) if (!keep.contains(a.pkg) && (a.lastUsed == 0 || now - a.lastUsed > MONTH)) out.add(a);
        out.sort((x, y) -> Long.compare(x.lastUsed, y.lastUsed));
        return out;
    }

    private void unusedTab(List<Scan.App> apps) {
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView n = text("Apps you haven't opened in a month. Uninstall what you don't need; Restrict the rest "
                + "(they still open normally).", 13, DIM, false);
        head.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
        if (!apps.isEmpty()) {
            head.addView(pill(selecting ? "Done" : "Select", ACCENT, false, () -> {
                selecting = !selecting;
                selected.clear();
                show();
            }));
        }
        head.setPadding(dp(2), 0, 0, dp(10));
        list.addView(head);
        if (apps.isEmpty()) { empty("Nothing here. Nice."); return; }
        if (selecting) {
            list.addView(pill("Select all " + apps.size(), DIM, false, () -> {
                for (Scan.App a : apps) selected.add(a.pkg);
                show();
            }));
            space(8);
        }
        for (Scan.App a : apps) {
            String when = a.lastUsed == 0 ? "Not opened in 90 days" : "Last opened " + ago(a.lastUsed);
            appRow(a, when + "  ·  " + size(a.sizeBytes), null, Row.UNUSED);
        }
    }

    /** Uninstall the selected apps: Android asks for each, one after another. */
    private void uninstallSelected() {
        if (selected.isEmpty()) { toast("Tick the apps to uninstall first"); return; }
        uninstallQueue.clear();
        uninstallQueue.addAll(selected);
        selecting = false;
        selected.clear();
        nextUninstall();
    }

    @SuppressWarnings("deprecation")
    private void nextUninstall() {
        if (uninstallQueue.isEmpty()) { onResume(); return; }
        String pkg = uninstallQueue.remove(0);
        try {
            Intent i = new Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.parse("package:" + pkg)).putExtra(Intent.EXTRA_RETURN_RESULT, true);
            startActivityForResult(i, REQ_UNINSTALL);
        } catch (Exception e) {
            nextUninstall();
        }
    }

    // ---- Battery: data hogs + background apps

    private List<Scan.App> background() {
        Set<String> keep = keep();
        List<Scan.App> out = new ArrayList<>();
        for (Scan.App a : scan.apps) if (!keep.contains(a.pkg) && (a.exempt || a.backgroundMs > 10 * 60_000L)) out.add(a);
        out.sort((x, y) -> Long.compare(y.backgroundMs, x.backgroundMs));
        return out;
    }

    private void batteryTab(List<Scan.App> apps) {
        section("Data hogs · last 24 hours");
        note("Big uploads and downloads in the background keep the radios busy and drain the battery.");
        if (hogs.isEmpty()) empty("No app moved 50 MB or more in the background.");
        for (Hogs.Hog h : hogs) {
            Scan.App a = app(h.pkg);
            String line = "↑ " + size(h.up) + " sent  ·  ↓ " + size(h.down) + " received";
            appRow(a, line, Hogs.tip(h), Row.HOG);
        }
        section("Running in the background");
        note("Ran over 10 min in the background in the last day, or allowed to run without limits. Keep the ones "
                + "that need it (messages, calls, banking, music, your watch, your car); Restrict the rest.");
        if (apps.isEmpty()) empty("Nothing here. Nice.");
        for (Scan.App a : apps) {
            String why = a.backgroundMs > 60_000 ? "Ran " + minutes(a.backgroundMs) + " in the background today" : "";
            if (a.exempt) why += (why.isEmpty() ? "" : "  ·  ") + "Unrestricted battery";
            appRow(a, why, null, Row.BACKGROUND);
        }
    }

    // ---- Storage

    private void storageTab(long caches) {
        long used = scan.totalBytes - scan.freeBytes;
        LinearLayout c = cardBox();
        c.addView(text(size(used) + " of " + size(scan.totalBytes) + " used", 17, TEXT, true));
        c.addView(bar(scan.totalBytes == 0 ? 0 : (float) used / scan.totalBytes), new LinearLayout.LayoutParams(-1, dp(8)) {{ topMargin = dp(10); bottomMargin = dp(10); }});
        LinearLayout r = new LinearLayout(this);
        r.addView(pill("Free up space", ACCENT, false, () -> open(new Intent(StorageManager.ACTION_MANAGE_STORAGE))));
        c.addView(r);
        add(c);

        if (!Environment.isExternalStorageManager()) {
            card("Allow All files access", "Then Tidy can clear every app's cache in one go (" + size(caches)
                    + " now), and find chat media and leftover files.", WARN, "Allow access",
                    () -> open(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName()))));
        } else {
            card("Clear all app caches", size(caches) + ". Safe: apps rebuild what they need (each may open a little "
                    + "slower once). Your data and logins stay.", ACCENT, "Clear all caches", this::clearCaches);
            chatCards();
            junkCards();
        }
        section("Biggest caches");
        note("App by app: tap Clear cache, then Storage & cache → Clear cache.");
        List<Scan.App> apps = new ArrayList<>(scan.apps);
        apps.sort((x, y) -> Long.compare(y.cacheBytes, x.cacheBytes));
        int shown = 0;
        for (Scan.App a : apps) {
            if (a.cacheBytes < 20 << 20 || shown++ >= 25) break;
            appRow(a, "Cache " + size(a.cacheBytes) + "  ·  total " + size(a.sizeBytes + a.cacheBytes), null, Row.CACHE);
        }
        if (shown == 0) empty("No app holds more than 20 MB of cache.");
    }

    /** WhatsApp / Telegram media, by kind: older than 3 months, your sent copies, or all. */
    private void chatCards() {
        if (chats == null || chats.kinds.isEmpty()) return;
        section("Chat media · " + size(chats.total));
        note("Photos, videos and files from WhatsApp and Telegram. Deleted media shows as \"not available\" in the chat. "
                + "Smaller media also makes WhatsApp's chat backup faster and lighter on battery.");
        for (ChatMedia.Kind k : chats.kinds) {
            LinearLayout c = cardBox();
            LinearLayout top = new LinearLayout(this);
            top.addView(text(k.app + " · " + k.name, 16, TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
            top.addView(text(size(k.allBytes), 16, TEXT, true));
            c.addView(top);
            TextView d = text(k.all.size() + " files" + (k.oldBytes > 0 ? "  ·  " + size(k.oldBytes) + " older than 3 months" : "")
                    + (k.sentBytes > 0 ? "  ·  " + size(k.sentBytes) + " you sent" : ""), 13, DIM, false);
            d.setPadding(0, dp(2), 0, dp(10));
            c.addView(d);
            LinearLayout b = new LinearLayout(this);
            if (k.oldBytes > 0) b.addView(pill("Older than 3 months", ACCENT, false,
                    () -> confirmDelete("Delete " + k.app + " " + k.name.toLowerCase() + " older than 3 months (" + size(k.oldBytes) + ")?", k.old)));
            if (k.sentBytes > 0) b.addView(pill("Sent copies", ACCENT, false,
                    () -> confirmDelete("Delete your sent " + k.name.toLowerCase() + " (" + size(k.sentBytes) + ")? The chat keeps a preview.", k.sent)));
            b.addView(pill("All", BAD, false,
                    () -> confirmDelete("Delete ALL " + k.app + " " + k.name.toLowerCase() + " (" + size(k.allBytes) + ")?", k.all)));
            c.addView(b);
            add(c);
        }
    }

    private void junkCards() {
        if (junk == null) return;
        boolean any = !junk.apks.isEmpty() || (!junk.thumbs.isEmpty() && junk.thumbBytes > 0) || !junk.empty.isEmpty();
        if (any) section("Leftover files");
        if (!junk.apks.isEmpty()) {
            card(junk.apks.size() + " installer files (.apk) · " + size(junk.apkBytes), "Left over after installing apps; "
                    + "the apps stay installed.", ACCENT, "Delete them",
                    () -> confirmDelete("Delete " + junk.apks.size() + " installer files?", junk.apks));
        }
        if (!junk.thumbs.isEmpty() && junk.thumbBytes > 0) {
            card("Thumbnail caches · " + size(junk.thumbBytes), "Small previews of photos; the gallery remakes them when needed.",
                    ACCENT, "Delete them", () -> confirmDelete("Delete the thumbnail caches?", junk.thumbs));
        }
        if (!junk.empty.isEmpty()) {
            card(junk.empty.size() + " empty folders", "Left behind by apps you removed.", ACCENT, "Delete them",
                    () -> confirmDelete("Delete " + junk.empty.size() + " empty folders?", junk.empty));
        }
        if (!junk.bigOld.isEmpty()) {
            section("Big files untouched for 3 months");
            note("Check before deleting: they may be videos or backups you want.");
            String root = Environment.getExternalStorageDirectory().getPath() + "/";
            for (int i = 0; i < Math.min(15, junk.bigOld.size()); i++) {
                File f = junk.bigOld.get(i);
                card(f.getName(), size(f.length()) + "  ·  " + f.getParent().replace(root, "") + "  ·  " + ago(f.lastModified()),
                        DIM, "Delete", () -> confirmDelete("Delete " + f.getName() + "?", java.util.Collections.singletonList(f)));
            }
        }
    }

    /** Every app's cache in one go, through Android's own confirmation (or Xiaomi's Cleaner). */
    private void clearCaches() {
        if (!Environment.isExternalStorageManager()) {
            toast("Allow All files access for Tidy, then tap Clear cache again");
            open(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName())));
            return;
        }
        if ("Xiaomi".equalsIgnoreCase(Build.MANUFACTURER)) {
            try {
                Intent miui = new Intent("miui.intent.action.GARBAGE_CLEANUP");
                if (getPackageManager().resolveActivity(miui, 0) != null) {
                    startActivity(miui);
                    toast("Opening Cleaner to clear app caches and boost RAM");
                    return;
                }
            } catch (Exception ignored) {
            }
        }
        try {
            Intent intent = new Intent(StorageManager.ACTION_CLEAR_APP_CACHE);
            if (Build.VERSION.SDK_INT >= 34) {
                ActivityOptions options = ActivityOptions.makeBasic();
                options.setShareIdentityEnabled(true);
                startActivityForResult(intent, REQ_CLEAR, options.toBundle());
            } else {
                startActivityForResult(intent, REQ_CLEAR);
            }
        } catch (Exception e) {
            toast("This phone doesn't offer it: clear caches app by app on the Storage tab");
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == REQ_UNINSTALL) { nextUninstall(); return; }
        if (request != REQ_CLEAR || scan == null || result != RESULT_OK) return;
        long before = 0;
        for (Scan.App a : scan.apps) before += a.cacheBytes;
        final long was = before;
        new Thread(() -> {
            try { Thread.sleep(3000); } catch (InterruptedException ignored) { }
            Scan s = Scan.run(this);
            long now = 0;
            for (Scan.App a : s.apps) now += a.cacheBytes;
            long freed = Math.max(0, was - now);
            runOnUiThread(() -> {
                scan = s;
                show();
                toast(freed > (1 << 20) ? "Cleared " + size(freed) : "Android cleared little: with plenty of free space "
                        + "it keeps recent caches. Clear a big one app by app below.");
            });
        }).start();
    }

    private void confirmDelete(String question, List<File> files) {
        new AlertDialog.Builder(this).setTitle(question).setMessage("This can't be undone.")
                .setPositiveButton("Delete", (d, w) -> new Thread(() -> {
                    long freed = Junk.delete(new ArrayList<>(files));
                    Junk j = Junk.run();
                    ChatMedia m = ChatMedia.run();
                    runOnUiThread(() -> {
                        junk = j;
                        chats = m;
                        toast("Freed " + size(freed));
                        show();
                    });
                }).start())
                .setNegativeButton("Cancel", null).show();
    }

    // ---- Security

    private List<Scan.App> security() {
        List<Scan.App> apps = new ArrayList<>();
        for (Scan.App a : scan.apps) if (!a.fromPlay || sensitive(a)) apps.add(a);
        apps.sort((x, y) -> Integer.compare(y.risks.size() + (y.fromPlay ? 0 : 3), x.risks.size() + (x.fromPlay ? 0 : 3)));
        return apps;
    }

    private void securityTab() {
        note("Apps from outside the Play Store, and any app with powerful access. Sideloaded apps skip Google's checks; "
                + "uninstall any you don't recognise or need.");
        List<Scan.App> apps = security();
        if (apps.isEmpty()) empty("Nothing here. Nice.");
        for (Scan.App a : apps) {
            String from = a.fromPlay ? "Play Store" : a.installer == null ? "Sideloaded (installer unknown or removed)"
                    : a.installer.contains("packageinstaller") ? "Sideloaded (APK file)" : "From " + a.installer;
            StringBuilder risks = new StringBuilder();
            for (String r : a.risks) risks.append("\n•  ").append(r);
            appRow(a, from, risks.length() == 0 ? null : risks.substring(1), Row.SECURITY);
        }
    }

    private static boolean sensitive(Scan.App a) {
        for (String r : a.risks) if (r.contains("accessibility") || r.contains("notifications") || r.contains("VPN") || r.contains("administrator")) return true;
        return false;
    }

    // ---- Health

    private void healthTab() {
        int fix = Checks.toFix(checks);
        section(fix == 0 ? "All good" : fix + (fix == 1 ? " thing to fix" : " things to fix"));
        for (Checks.Check c : checks) {
            if (c.state != Checks.State.FIX) continue;
            if (c.action == null) card(c.title, c.detail, WARN, "OK", () -> { });
            else card(c.title, c.detail, WARN, c.action, () -> open(c.open));
        }
        List<Checks.Check> ok = new ArrayList<>();
        for (Checks.Check c : checks) if (c.state == Checks.State.OK) ok.add(c);
        if (!ok.isEmpty()) {
            section("Looks good");
            LinearLayout box = cardBox();
            for (Checks.Check c : ok) {
                TextView t = text("✓  " + c.title, 14, TEXT, false);
                t.setPadding(0, dp(4), 0, dp(4));
                box.addView(t);
            }
            add(box);
        }

        section("Phone");
        ActivityManager.MemoryInfo mem = new ActivityManager.MemoryInfo();
        getSystemService(ActivityManager.class).getMemoryInfo(mem);
        Intent battery = registerReceiver(null, new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int health = battery == null ? 0 : battery.getIntExtra(BatteryManager.EXTRA_HEALTH, 0);
        int cycles = battery == null ? -1 : battery.getIntExtra("android.os.extra.CYCLE_COUNT", -1);
        String b = health == BatteryManager.BATTERY_HEALTH_GOOD ? "Battery health good" : "Battery health: check in Settings → Battery";
        if (cycles >= 0) b += "  ·  " + cycles + " charge cycles";
        card(b, "Memory free " + size(mem.availMem) + " of " + size(mem.totalMem) + (mem.lowMemory ? " (low: close some apps)" : ""),
                ACCENT, "Battery usage", () -> open(new Intent(Intent.ACTION_POWER_USAGE_SUMMARY)));
        card("App updates", "Play Store → your profile → Manage apps & device → Update all.", ACCENT, "Open Play Store", () -> {
            Intent play = getPackageManager().getLaunchIntentForPackage("com.android.vending");
            if (play != null) open(play);
        });

        List<Checks.Check> advice = new ArrayList<>();
        for (Checks.Check c : checks) if (c.state == Checks.State.ADVICE) advice.add(c);
        if (!advice.isEmpty()) {
            section("Worth a look now and then");
            for (Checks.Check c : advice) card(c.title, c.detail, ACCENT, c.action, () -> open(c.open));
        }

        section("Reminder");
        LinearLayout box = cardBox();
        Switch sw = new Switch(this);
        sw.setText("Remind me to tidy up once a month");
        sw.setTextColor(TEXT);
        sw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        sw.setChecked(Reminder.on(this));
        sw.setOnCheckedChangeListener((v, on) -> {
            if (on && Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != 0) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 3);
            }
            Reminder.set(this, on);
        });
        box.addView(sw);
        TextView d = text("One notification a month: how many apps went unused and how much cache built up.", 13, DIM, false);
        d.setPadding(0, dp(4), 0, 0);
        box.addView(d);
        add(box);

        Set<String> keep = keep();
        if (!keep.isEmpty()) {
            card(keep.size() + " apps marked Keep", "They're hidden from Unused and Battery.", DIM, "Show them all again", () -> {
                prefs.edit().remove("keep").apply();
                show();
            });
        }
    }

    // ---- Rows, cards and small pieces

    private enum Row { UNUSED, BACKGROUND, HOG, CACHE, SECURITY }

    private Scan.App app(String pkg) {
        for (Scan.App a : scan.apps) if (a.pkg.equals(pkg)) return a;
        Scan.App a = new Scan.App();
        a.pkg = pkg;
        try {
            a.label = String.valueOf(getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0)));
        } catch (Exception e) {
            a.label = pkg;
        }
        return a;
    }

    private void appRow(Scan.App a, String detail, String extra, Row kind) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        c.setBackground(round(CARD, 18));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        if (selecting && kind == Row.UNUSED) {
            CheckBox box = new CheckBox(this);
            box.setChecked(selected.contains(a.pkg));
            box.setClickable(false);
            top.addView(box);
        }
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(icon(a.pkg));
        top.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(dp(12), 0, 0, 0);
        words.addView(text(a.label, 16, TEXT, true));
        if (detail != null && !detail.isEmpty()) words.addView(text(detail, 13, DIM, false));
        top.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        c.addView(top);
        if (extra != null) {
            TextView t = text(extra, 13, kind == Row.SECURITY ? WARN : TEXT, false);
            t.setPadding(dp(52), dp(8), 0, 0);
            c.addView(t);
        }

        if (selecting && kind == Row.UNUSED) {
            c.setOnClickListener(v -> {
                if (!selected.remove(a.pkg)) selected.add(a.pkg);
                show();
            });
            add(c);
            return;
        }
        LinearLayout buttons = new LinearLayout(this);
        buttons.setPadding(dp(52), dp(10), 0, 0);
        switch (kind) {
            case CACHE: buttons.addView(pill("Clear cache", ACCENT, false, () -> details(a, "Storage & cache → Clear cache"))); break;
            case SECURITY: buttons.addView(pill("Details", ACCENT, false, () -> details(a, "Check Permissions, and turn off what it doesn't need"))); break;
            case HOG: buttons.addView(pill("Open app", ACCENT, false, () -> {
                Intent l = getPackageManager().getLaunchIntentForPackage(a.pkg);
                if (l != null) open(l); else details(a, null);
            }));
                buttons.addView(pill("Restrict", DIM, false, () -> details(a, "App battery usage → Restricted"))); break;
            default: buttons.addView(pill("Restrict", ACCENT, false, () -> details(a, "App battery usage → Restricted")));
        }
        if (kind == Row.UNUSED || kind == Row.BACKGROUND || kind == Row.SECURITY) {
            buttons.addView(pill("Uninstall", BAD, false, () -> open(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg)))));
        }
        if (kind == Row.UNUSED || kind == Row.BACKGROUND) buttons.addView(pill("Keep", DIM, false, () -> {
            Set<String> k = new HashSet<>(keep());
            k.add(a.pkg);
            prefs.edit().putStringSet("keep", k).apply();
            show();
        }));
        c.addView(buttons);
        c.setOnClickListener(v -> details(a, null));
        add(c);
    }

    private Drawable icon(String pkg) {
        Drawable d = icons.get(pkg);
        if (d == null) {
            try { d = getPackageManager().getApplicationIcon(pkg); } catch (Exception e) { d = getDrawable(android.R.drawable.sym_def_app_icon); }
            icons.put(pkg, d);
        }
        return d;
    }

    private void card(String title, String body, int color, String action, Runnable r) {
        LinearLayout c = cardBox();
        c.addView(text(title, 16, TEXT, true));
        TextView b = text(body, 13, DIM, false);
        b.setPadding(0, dp(3), 0, dp(10));
        c.addView(b);
        LinearLayout row = new LinearLayout(this);
        row.addView(pill(action, color, false, r));
        c.addView(row);
        add(c);
    }

    private LinearLayout cardBox() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        c.setBackground(round(CARD, 18));
        return c;
    }

    private LinearLayout tile(String value, String label) { return tile(value, label, TEXT); }

    private LinearLayout tile(String value, String label, int color) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(text(value, 19, color, true));
        t.addView(text(label, 12, DIM, false));
        return t;
    }

    private View bar(float fraction) {
        LinearLayout track = new LinearLayout(this);
        track.setBackground(round(CARD2, 4));
        View fill = new View(this);
        fill.setBackground(round(fraction > 0.85f ? WARN : ACCENT, 4));
        track.addView(fill, new LinearLayout.LayoutParams(0, -1, Math.max(0.01f, fraction)));
        track.addView(new View(this), new LinearLayout.LayoutParams(0, -1, Math.max(0.01f, 1 - fraction)));
        return track;
    }

    private void section(String s) {
        TextView t = text(s.toUpperCase(), 12, ACCENT, true);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(2), dp(16), dp(2), dp(8));
        list.addView(t);
    }

    private void note(String s) {
        TextView t = text(s, 13, DIM, false);
        t.setPadding(dp(2), 0, dp(2), dp(10));
        list.addView(t);
    }

    private void empty(String s) {
        TextView t = text(s, 14, DIM, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(16), 0, dp(16));
        list.addView(t, new LinearLayout.LayoutParams(-1, -2));
    }

    private void space(int h) { list.addView(new View(this), new LinearLayout.LayoutParams(1, dp(h))); }

    private void add(View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(10);
        list.addView(v, lp);
    }

    /** A rounded button: filled (primary) or outlined. */
    private TextView pill(String s, int color, boolean filled, Runnable r) {
        TextView b = text(s, 13, filled ? BG : color, true);
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable g = round(filled ? color : 0, 18);
        if (!filled) g.setStroke(dp(1), color);
        b.setBackground(g);
        b.setOnClickListener(v -> r.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    private LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, -2, 1); }

    // ---- Helpers

    private void details(Scan.App a, String hint) {
        open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg)));
        if (hint != null) toast(hint);
    }

    /** Opens the first of [intents] the phone has. */
    private void open(Intent... intents) {
        for (Intent i : intents) {
            try {
                startActivity(i);
                return;
            } catch (ActivityNotFoundException | SecurityException ignored) {
            }
        }
        toast("This phone doesn't have that page");
    }

    private Set<String> keep() { return prefs.getStringSet("keep", new HashSet<>()); }

    private String size(long b) { return Formatter.formatShortFileSize(this, b); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private static String ago(long t) {
        long days = (System.currentTimeMillis() - t) / Scan.DAY;
        return days < 60 ? days + " days ago" : (days / 30) + " months ago";
    }

    private static String minutes(long ms) {
        long m = ms / 60_000;
        return m < 60 ? m + " min" : (m / 60) + " h " + (m % 60) + " min";
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setGravity(Gravity.START);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
