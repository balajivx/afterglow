package com.pixelcontrols.brightness;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.provider.Settings;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * Auto brightness follows ONLY the level chosen in Pixel Controls (the user's rule, 2026-12-09).
 *
 * Stock Android learns from the brightness slider while Auto is on: one drag to 85% in a dim room (09:04 that
 * morning) became a saved "user point" and kept the screen at 276 nits indoors. Pixel's Device Health Services
 * also pushes its own learned curve. Here, whenever the slider is moved in Auto (screen_auto_brightness_adj
 * changes), Auto is switched on, or a learned curve shows up, the guard (timing below):
 *  - clears the display's brightness configuration (drops the slider's user point + any learned curve; Android
 *    also resets its slider adjustment to 0), and
 *  - sets the user's own Auto level (Phone Brightness section) as a curve: Android's default curve scaled in nits.
 *    (Apps can't write screen_auto_brightness_adj: "You cannot change private secure settings".)
 * When: a slider move in Auto is the user's choice for NOW (the user's rule, 2026-12-09): it stays until the screen
 * turns off (locked, or put aside and timed out), then the guard clears it. Toggling Auto off and on clears at once.
 * Waiting for screen-off with the app closed: a job that holds a SCREEN_OFF receiver (jobs end after ~10 min, so it
 * asks to be run again; a run that finds the screen already off clears straight away).
 *
 * Works with the app closed: a JobScheduler content-trigger job on the two settings (re-armed after each run) plus
 * an hourly check. Needs CONFIGURE_DISPLAY_BRIGHTNESS (granted once over adb by install.sh).
 */
public final class AutoBrightnessGuard extends JobService {
    private static final String TAG = "AutoBrightnessGuard";
    private static final int JOB_TRIGGER = 7311, JOB_HOURLY = 7312, JOB_WAIT_OFF = 7313;
    private static final String PREFS = "brightness_mode", K_LEVEL = "auto_level";

    /** The user's Auto level, -1 (dimmest) .. +1 (brightest); 0 = Android's standard curve. */
    public static float level(Context c) { return prefs(c).getFloat(K_LEVEL, 0f); }

    /** Only the Phone Brightness section calls this. */
    public static void setLevel(Context c, float level) {
        prefs(c).edit().putFloat(K_LEVEL, Math.max(-1f, Math.min(1f, level))).apply();
        enforce(c, true);
    }

    /** While dragging the app's bar: keep the level and show it at once. */
    public static void previewLevel(Context c, float level) {
        float l = Math.max(-1f, Math.min(1f, level));
        prefs(c).edit().putFloat(K_LEVEL, l).commit();
        apply(c, l, false);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean auto(Context c) {
        try {
            return Settings.System.getInt(c.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Android's adjustment: only the phone's own slider (in Auto) moves it; clearing puts it back to 0. */
    static float adj(Context c) {
        try {
            return Settings.System.getFloat(c.getContentResolver(), "screen_auto_brightness_adj", 0f);
        } catch (RuntimeException e) {
            return 0f;
        }
    }

    /** Nits multiplier for a level: -1 = a quarter as bright, 0 = standard, +1 = 2.5x (capped by the panel). */
    static float factor(float level) {
        return level >= 0 ? 1f + 1.5f * level : 1f + 0.75f * level;
    }

    static String tag(float level) { return "pixelcontrols:" + Math.round(level * 100); }

    private static Object call(Object o, String name, Class<?>[] types, Object... args) throws Exception {
        return o.getClass().getMethod(name, types).invoke(o, args);
    }

    /** Is the display using exactly the curve we'd set for this level (none for standard)? */
    static boolean ours(Context c, float level) {
        try {
            DisplayManager dm = c.getSystemService(DisplayManager.class);
            Object cfg = DisplayManager.class.getMethod("getBrightnessConfiguration").invoke(dm);
            if (Math.round(level * 100) == 0) return cfg == null;
            return cfg != null && tag(level).equals(call(cfg, "getDescription", new Class<?>[0]));
        } catch (Throwable t) {
            return true;   // can't tell: don't fight
        }
    }

    /**
     * Sets the display's curve for this level. clear: first drop whatever is there (the slider's user point, a
     * learned curve); Android also puts the slider adjustment back to 0 then.
     */
    static boolean apply(Context c, float level, boolean clear) {
        try {
            DisplayManager dm = c.getSystemService(DisplayManager.class);
            Class<?> bc = Class.forName("android.hardware.display.BrightnessConfiguration");
            Method set = DisplayManager.class.getMethod("setBrightnessConfiguration", bc);
            if (clear || Math.round(level * 100) == 0) set.invoke(dm, (Object) null);
            if (Math.round(level * 100) == 0) return true;
            Object def = DisplayManager.class.getMethod("getDefaultBrightnessConfiguration").invoke(dm);
            android.util.Pair<?, ?> curve = (android.util.Pair<?, ?>) call(def, "getCurve", new Class<?>[0]);
            float[] lux = ((float[]) curve.first).clone(), nits = ((float[]) curve.second).clone();
            float f = factor(level);
            for (int i = 0; i < nits.length; i++) {
                nits[i] *= f;
                if (i > 0 && nits[i] < nits[i - 1]) nits[i] = nits[i - 1];   // must not go down
            }
            Class<?> b = Class.forName("android.hardware.display.BrightnessConfiguration$Builder");
            Object builder = b.getConstructor(float[].class, float[].class).newInstance(lux, nits);
            b.getMethod("setDescription", String.class).invoke(builder, tag(level));
            set.invoke(dm, b.getMethod("build").invoke(builder));
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "apply refused: " + t);
            return false;
        }
    }

    /**
     * Puts Auto back to the user's level. force: clear even if nothing looks changed (Auto just switched on, or the
     * level was just set in the app). Returns what it did, for the log.
     */
    public static synchronized String enforce(Context ctx, boolean force) {
        Context c = ctx.getApplicationContext();
        if (!auto(c)) return "manual: nothing to do";
        float want = level(c), have = adj(c);
        boolean moved = have != 0f, mine = ours(c, want);
        if (!force && !moved && mine) return "unchanged";
        boolean ok = apply(c, want, true);
        String r = (force ? "forced" : moved ? "phone slider moved (adj " + have + ")" : "other curve set")
                + " -> level " + Math.round(want * 50) + (ok ? ", learning cleared" : ", REFUSED (permission?)");
        Log.i(TAG, r);
        return r;
    }

    /** Arms the watch (app start, boot, after each run). */
    public static void schedule(Context ctx) {
        Context c = ctx.getApplicationContext();
        JobScheduler js = c.getSystemService(JobScheduler.class);
        ComponentName cn = new ComponentName(c, AutoBrightnessGuard.class);
        try {
            js.schedule(new JobInfo.Builder(JOB_TRIGGER, cn)
                    .addTriggerContentUri(new JobInfo.TriggerContentUri(
                            Settings.System.getUriFor("screen_auto_brightness_adj"), 0))
                    .addTriggerContentUri(new JobInfo.TriggerContentUri(
                            Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS_MODE), 0))
                    .setTriggerContentUpdateDelay(300).setTriggerContentMaxDelay(1500).build());
            if (js.getPendingJob(JOB_HOURLY) == null)
                js.schedule(new JobInfo.Builder(JOB_HOURLY, cn).setPeriodic(3600_000L, 30 * 60_000L).setPersisted(true).build());
        } catch (RuntimeException e) {
            Log.w(TAG, "schedule failed", e);
        }
    }

    static boolean screenOn(Context c) {
        try {
            return c.getSystemService(android.os.PowerManager.class).isInteractive();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The slider was moved in Auto with the screen on: keep it until the screen goes off. */
    static void waitForScreenOff(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js.getPendingJob(JOB_WAIT_OFF) != null) return;
        js.schedule(new JobInfo.Builder(JOB_WAIT_OFF, new ComponentName(c, AutoBrightnessGuard.class))
                .setBackoffCriteria(10_000L, JobInfo.BACKOFF_POLICY_LINEAR).build());
        Log.i(TAG, "phone slider moved in Auto: kept until the screen goes off");
    }

    private android.content.BroadcastReceiver offReceiver;

    @Override
    public boolean onStartJob(final JobParameters p) {
        final Context c = getApplicationContext();
        if (p.getJobId() == JOB_WAIT_OFF) {
            if (!auto(c)) return false;                         // Auto went off meanwhile: nothing to keep
            if (!screenOn(c)) { enforce(c, true); return false; }
            offReceiver = new android.content.BroadcastReceiver() {
                @Override public void onReceive(Context x, android.content.Intent i) {
                    try { unregisterReceiver(this); } catch (RuntimeException ignored) {}
                    offReceiver = null;
                    new Thread(() -> {
                        try { Log.i(TAG, "screen off: " + enforce(c, true)); } finally { jobFinished(p, false); }
                    }, "auto-brightness-off").start();
                }
            };
            registerReceiver(offReceiver, new android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF));
            return true;                                        // keep running (process alive) until screen off
        }
        boolean modeChanged = false;
        Uri[] uris = p.getTriggeredContentUris();
        if (uris != null) for (Uri u : uris)
            if (u.toString().endsWith(Settings.System.SCREEN_BRIGHTNESS_MODE)) modeChanged = true;
        final boolean toggled = modeChanged;
        new Thread(() -> {
            try {
                if (toggled) {
                    cancelWait(c);
                    enforce(c, true);   // Auto switched (off and) on: start clean at the user's level now
                } else if (auto(c) && (adj(c) != 0f || !ours(c, level(c)))) {
                    // slider moved (or Device Health followed it with a learned curve): keep while screen is on
                    if (screenOn(c)) waitForScreenOff(c); else enforce(c, false);
                }
            } finally {
                if (p.getJobId() == JOB_TRIGGER) schedule(c);
                jobFinished(p, false);
            }
        }, "auto-brightness-guard").start();
        return true;
    }

    static void cancelWait(Context c) {
        c.getSystemService(JobScheduler.class).cancel(JOB_WAIT_OFF);
    }

    @Override
    public boolean onStopJob(JobParameters p) {
        if (p.getJobId() == JOB_WAIT_OFF) {
            if (offReceiver != null) {
                try { unregisterReceiver(offReceiver); } catch (RuntimeException ignored) {}
                offReceiver = null;
            }
            return true;   // Android ended it (time limit): run again; screen already off then = clear at once
        }
        if (p.getJobId() == JOB_TRIGGER) schedule(getApplicationContext());
        return false;
    }
}
