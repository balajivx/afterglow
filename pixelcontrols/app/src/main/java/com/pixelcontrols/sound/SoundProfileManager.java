package com.pixelcontrols.sound;

import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.provider.Settings;
import android.util.Log;

/**
 * Sound profiles: Normal (your own volumes), Silent (vibrate, media muted), Night (ring 40%, notifications and media
 * off).
 *
 * Two Android rules make this fragile, so everything is checked:
 *  - Changing the ringer mode needs Do Not Disturb access (install.sh grants it: `cmd notification allow_dnd`).
 *  - Android 16+ "audio hardening" silently ignores volume / ringer changes from an app in the background. They only
 *    work while a Pixel Controls screen is in front: the tile therefore opens SoundApplyActivity (invisible) to apply.
 * applyProfile reads the result back; a profile counts as active only once the phone actually shows it.
 */
public final class SoundProfileManager {

    private static final String TAG = "SoundProfileManager";
    private static final String PREFS_NAME = "sound_profile_prefs";
    private static final String KEY_ACTIVE_PROFILE = "active_profile";
    private static final String KEY_SAVED_RING = "saved_ring_volume";
    private static final String KEY_SAVED_NOTIF = "saved_notif_volume";
    private static final String KEY_SAVED_MUSIC = "saved_music_volume";

    public static final int PROFILE_NORMAL = 0;
    public static final int PROFILE_SILENT = 1;
    public static final int PROFILE_NIGHT = 2;

    /** Outcome of applyProfile. */
    public enum Result { OK, NO_ACCESS, BLOCKED_IN_BACKGROUND }

    private SoundProfileManager() {}

    /** Do Not Disturb access (required for ringer mode changes). */
    public static boolean hasNotificationPolicyAccess(Context context) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        return nm != null && nm.isNotificationPolicyAccessGranted();
    }

    public static Intent notificationPolicyAccessIntent() {
        return new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
    }

    /** Open settings to grant Do Not Disturb access (from an activity; tiles use TileLaunch). */
    public static void requestNotificationPolicyAccess(Context context) {
        Intent intent = notificationPolicyAccessIntent();
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static final String KEY_NIGHT_RING = "night_ring_volume";

    /** Night's ring level: chosen on the Sound levels page, else 40%. */
    static int nightRing(Context c, AudioManager am) {
        int max = am.getStreamMaxVolume(AudioManager.STREAM_RING);
        int v = prefs(c).getInt(KEY_NIGHT_RING, -1);
        return v >= 1 && v <= max ? v : Math.max(1, Math.round(max * 0.40f));
    }

    /** What Normal restores for a stream (ring, notification or media): saved, else the defaults. */
    public static int normalLevel(Context c, int stream) {
        AudioManager am = c.getSystemService(AudioManager.class);
        int max = am.getStreamMaxVolume(stream);
        String key = stream == AudioManager.STREAM_RING ? KEY_SAVED_RING : stream == AudioManager.STREAM_NOTIFICATION ? KEY_SAVED_NOTIF : KEY_SAVED_MUSIC;
        int def = Math.max(1, Math.round(max * (stream == AudioManager.STREAM_MUSIC ? 0.60f : 0.70f)));
        int v = prefs(c).getInt(key, def);
        // The ring can't be 0 in Normal (Android would switch to vibrate); notifications and media can.
        return Math.max(stream == AudioManager.STREAM_RING ? 1 : 0, Math.min(max, v));
    }

    public static void setNormalLevel(Context c, int stream, int value) {
        String key = stream == AudioManager.STREAM_RING ? KEY_SAVED_RING : stream == AudioManager.STREAM_NOTIFICATION ? KEY_SAVED_NOTIF : KEY_SAVED_MUSIC;
        prefs(c).edit().putInt(key, Math.max(stream == AudioManager.STREAM_RING ? 1 : 0, value)).apply();
    }

    public static int nightRingLevel(Context c) {
        return nightRing(c, c.getSystemService(AudioManager.class));
    }

    public static void setNightRingLevel(Context c, int value) {
        prefs(c).edit().putInt(KEY_NIGHT_RING, Math.max(1, value)).apply();
    }

    /** "Don't change": the profile leaves that volume as it is. */
    public static final int KEEP = -1;

    /**
     * Every level a profile sets (30 Nov: Night and Silent got all of them, the user's request), KEEP where it
     * leaves one alone. Normal: what it brings back (ring, notifications, media always; alarms and calls once
     * remembered, so a Night or Silent that changed them is undone). Silent never sets ring or notifications:
     * the ringer is on vibrate, and raising the ring would turn the sound back on.
     */
    public static int level(Context c, int profile, int stream) {
        AudioManager am = c.getSystemService(AudioManager.class);
        boolean ringish = stream == AudioManager.STREAM_RING || stream == AudioManager.STREAM_NOTIFICATION;
        if (profile == PROFILE_NORMAL) {
            if (ringish || stream == AudioManager.STREAM_MUSIC) return normalLevel(c, stream);
            return prefs(c).getInt("saved_" + stream, KEEP);
        }
        if (profile == PROFILE_SILENT && ringish) return KEEP;
        if (profile == PROFILE_NIGHT && stream == AudioManager.STREAM_RING) return nightRing(c, am);
        int def = stream == AudioManager.STREAM_MUSIC || stream == AudioManager.STREAM_NOTIFICATION ? 0 : KEEP;
        int v = prefs(c).getInt((profile == PROFILE_NIGHT ? "night_" : "silent_") + stream, def);
        return v < 0 ? KEEP : Math.min(v, am.getStreamMaxVolume(stream));
    }

    public static void setLevel(Context c, int profile, int stream, int v) {
        boolean ringish = stream == AudioManager.STREAM_RING || stream == AudioManager.STREAM_NOTIFICATION;
        if (profile == PROFILE_NORMAL) {
            if (ringish || stream == AudioManager.STREAM_MUSIC) setNormalLevel(c, stream, v);
            else prefs(c).edit().putInt("saved_" + stream, v).apply();
        } else if (profile == PROFILE_NIGHT && stream == AudioManager.STREAM_RING) {
            setNightRingLevel(c, v);
        } else if (!(profile == PROFILE_SILENT && ringish)) {
            prefs(c).edit().putInt((profile == PROFILE_NIGHT ? "night_" : "silent_") + stream, v).apply();
        }
    }

    /** The volumes a profile may set besides the ringer, notifications before the ring (see applyProfile). */
    private static final int[] ORDER = {AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_RING, AudioManager.STREAM_MUSIC,
            AudioManager.STREAM_ALARM, AudioManager.STREAM_VOICE_CALL};

    private static boolean at(Context c, AudioManager am, int profile, int stream) {
        int want = level(c, profile, stream);
        if (want == KEEP) return true;
        if (stream == AudioManager.STREAM_NOTIFICATION && notificationFollowsRing(c)) return true;
        return am.getStreamVolume(stream) == Math.max(want, minOf(am, stream));
    }

    private static int minOf(AudioManager am, int stream) {
        try { return am.getStreamMinVolume(stream); } catch (Exception e) { return 0; }
    }

    /**
     * Whether notification volume follows the ring volume on this phone (one "Ring & notification" slider).
     * Then setting notifications after the ring overwrote the ring (the profile's ring level came out wrong).
     */
    public static boolean notificationFollowsRing(Context c) {
        try {
            // Android keeps the alias table private; Settings exposes it as this flag on Pixels.
            int sep = android.provider.Settings.Secure.getInt(c.getContentResolver(), "volume_separate_notification", -1);
            if (sep == 0) return true;
            if (sep == 1) return false;
        } catch (Exception ignored) { }
        return prefs(c).getBoolean("notif_linked", false);
    }

    static void learnLinked(Context c, boolean linked) {
        prefs(c).edit().putBoolean("notif_linked", linked).apply();
    }

    /** What the phone is actually set to right now (no stored guesses). */
    public static int detectProfile(Context context) {
        AudioManager am = context.getSystemService(AudioManager.class);
        if (am == null) return prefs(context).getInt(KEY_ACTIVE_PROFILE, PROFILE_NORMAL);
        int mode = am.getRingerMode();
        if (mode == AudioManager.RINGER_MODE_VIBRATE || mode == AudioManager.RINGER_MODE_SILENT) return PROFILE_SILENT;
        int ring = am.getStreamVolume(AudioManager.STREAM_RING);
        int notif = am.getStreamVolume(AudioManager.STREAM_NOTIFICATION);
        int music = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        boolean nightLike = Math.abs(ring - nightRing(context, am)) <= 1 && at(context, am, PROFILE_NIGHT, AudioManager.STREAM_NOTIFICATION)
                && at(context, am, PROFILE_NIGHT, AudioManager.STREAM_MUSIC);
        boolean normalLike = ring == normalLevel(context, AudioManager.STREAM_RING) && music == normalLevel(context, AudioManager.STREAM_MUSIC)
                && (notif == normalLevel(context, AudioManager.STREAM_NOTIFICATION) || notificationFollowsRing(context));
        if (nightLike && (!normalLike || prefs(context).getInt(KEY_ACTIVE_PROFILE, PROFILE_NORMAL) == PROFILE_NIGHT)) return PROFILE_NIGHT;
        return PROFILE_NORMAL;
    }

    public static int getActiveProfile(Context context) {
        return detectProfile(context);
    }

    private static boolean matches(Context c, AudioManager am, int profile) {
        int mode = am.getRingerMode();
        int ring = am.getStreamVolume(AudioManager.STREAM_RING);
        int notif = am.getStreamVolume(AudioManager.STREAM_NOTIFICATION);
        int music = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        switch (profile) {
            case PROFILE_SILENT:
            case PROFILE_NIGHT: {
                if (mode != (profile == PROFILE_SILENT ? AudioManager.RINGER_MODE_VIBRATE : AudioManager.RINGER_MODE_NORMAL)) return false;
                for (int st : ORDER) if (!at(c, am, profile, st)) return false;
                return true;
            }
            default:             return mode == AudioManager.RINGER_MODE_NORMAL && ring > 0;
        }
    }

    // Only change what differs: every ringer/volume change makes the system UI (which also runs Quick Settings) do
    // work, and fewer changes keep the next tile tap quick.
    private static final StringBuilder STEPS = new StringBuilder();

    private static void ringer(AudioManager am, int mode) {
        long t = android.os.SystemClock.uptimeMillis();
        if (am.getRingerMode() != mode) am.setRingerMode(mode);
        STEPS.append(" ringer:").append(android.os.SystemClock.uptimeMillis() - t);
    }

    private static void volume(AudioManager am, int stream, int index) {
        long t = android.os.SystemClock.uptimeMillis();
        if (am.getStreamVolume(stream) != index) am.setStreamVolume(stream, index, 0);
        STEPS.append(" vol").append(stream).append(':').append(android.os.SystemClock.uptimeMillis() - t);
    }

    /**
     * Applies a profile and checks the phone really changed. Call from a Pixel Controls screen in front
     * (MainActivity / SoundApplyActivity): from the background Android 16+ ignores it (BLOCKED_IN_BACKGROUND).
     */
    public static Result applyProfile(Context context, int profile) {
        long t0 = android.os.SystemClock.uptimeMillis();
        AudioManager am = context.getSystemService(AudioManager.class);
        if (am == null) return Result.BLOCKED_IN_BACKGROUND;
        boolean dnd = hasNotificationPolicyAccess(context);
        // Leaving Silent needs DND access too (vibrate -> normal is a ringer mode change).
        if (!dnd && (profile != PROFILE_NORMAL || am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL)) {
            Log.w(TAG, "no Do Not Disturb access");
            return Result.NO_ACCESS;
        }
        STEPS.setLength(0);
        STEPS.append(" pre:").append(android.os.SystemClock.uptimeMillis() - t0);
        SharedPreferences prefs = prefs(context);
        int maxRing = am.getStreamMaxVolume(AudioManager.STREAM_RING);
        int maxNotif = am.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION);
        int maxMusic = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);

        // Leaving Normal: remember your volumes. 30 Nov fix: only when Normal is also what we last applied. Night
        // (ring 3 of 7) with media or a notification turned up afterwards *looks* like Normal, and saving then
        // made Night's quiet ring Normal's ring for good (the phone was found stuck at ring 3 in Normal).
        if (profile != PROFILE_NORMAL && detectProfile(context) == PROFILE_NORMAL
                && prefs.getInt(KEY_ACTIVE_PROFILE, PROFILE_NORMAL) == PROFILE_NORMAL) {
            int ring = am.getStreamVolume(AudioManager.STREAM_RING);
            int notif = am.getStreamVolume(AudioManager.STREAM_NOTIFICATION);
            int music = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            prefs.edit()
                    .putInt(KEY_SAVED_RING, ring > 0 ? ring : Math.max(1, Math.round(maxRing * 0.70f)))
                    .putInt(KEY_SAVED_NOTIF, notif)
                    .putInt(KEY_SAVED_MUSIC, music)
                    .putInt("saved_" + AudioManager.STREAM_ALARM, am.getStreamVolume(AudioManager.STREAM_ALARM))
                    .putInt("saved_" + AudioManager.STREAM_VOICE_CALL, am.getStreamVolume(AudioManager.STREAM_VOICE_CALL))
                    .apply();   // saved in the background: the tap doesn't wait for the disk
        }

        try {
            switch (profile) {
                case PROFILE_SILENT:
                case PROFILE_NIGHT:
                    ringer(am, profile == PROFILE_SILENT ? AudioManager.RINGER_MODE_VIBRATE : AudioManager.RINGER_MODE_NORMAL);
                    // Notifications before the ring: where one follows the other, the ring's level must win.
                    for (int st : ORDER) {
                        int v = level(context, profile, st);
                        if (v != KEEP) volume(am, st, Math.max(v, minOf(am, st)));
                    }
                    break;
                case PROFILE_NORMAL:
                default:
                    ringer(am, AudioManager.RINGER_MODE_NORMAL);
                    // 30 Nov: notifications used to be set after the ring, so where they're linked the ring
                    // came out at the notification level. Ring last, then check whether they moved together.
                    int notifTo = normalLevel(context, AudioManager.STREAM_NOTIFICATION), ringTo = normalLevel(context, AudioManager.STREAM_RING);
                    volume(am, AudioManager.STREAM_NOTIFICATION, notifTo);
                    volume(am, AudioManager.STREAM_RING, ringTo);
                    if (notifTo != ringTo) learnLinked(context, am.getStreamVolume(AudioManager.STREAM_NOTIFICATION) == ringTo);
                    volume(am, AudioManager.STREAM_MUSIC, normalLevel(context, AudioManager.STREAM_MUSIC));
                    for (int st : new int[]{AudioManager.STREAM_ALARM, AudioManager.STREAM_VOICE_CALL}) {
                        int v = level(context, PROFILE_NORMAL, st);
                        if (v != KEEP) volume(am, st, Math.max(v, minOf(am, st)));
                    }
                    break;
            }
        } catch (SecurityException e) {
            Log.w(TAG, "refused", e);
            return Result.NO_ACCESS;
        }
        // Android applies a ringer change a moment later (vibrate in particular): give it up to 0.3 s before
        // deciding it was refused, instead of falling back to the slow screen that closes the panel.
        STEPS.append(" set@").append(android.os.SystemClock.uptimeMillis() - t0);
        boolean ok = matches(context, am, profile);
        int polls = 0;
        for (int i = 0; !ok && i < 10; i++, polls++) {
            try { Thread.sleep(30); } catch (InterruptedException e) { break; }
            ok = matches(context, am, profile);
        }
        Log.i(TAG, "profile " + profile + (ok ? " applied" : " NOT applied (Android ignored it: app not in front)")
                + " in " + (android.os.SystemClock.uptimeMillis() - t0) + " ms" + STEPS + " polls=" + polls
                + " ringer=" + am.getRingerMode() + " ring=" + am.getStreamVolume(AudioManager.STREAM_RING)
                + " notif=" + am.getStreamVolume(AudioManager.STREAM_NOTIFICATION) + " music=" + am.getStreamVolume(AudioManager.STREAM_MUSIC));
        if (!ok) return Result.BLOCKED_IN_BACKGROUND;
        prefs.edit().putInt(KEY_ACTIVE_PROFILE, profile).apply();
        return Result.OK;
    }

    public static int nextProfile(Context context) {
        return (detectProfile(context) + 1) % 3;
    }

    public static String getProfileName(int profile) {
        switch (profile) {
            case PROFILE_SILENT: return "Silent";
            case PROFILE_NIGHT: return "Night Mode";
            case PROFILE_NORMAL:
            default: return "Normal";
        }
    }

    public static String getProfileDescription(int profile) {
        switch (profile) {
            case PROFILE_SILENT: return "Vibrate; media and the rest at Silent's levels";
            case PROFILE_NIGHT: return "Quiet ring; the rest at Night's levels";
            case PROFILE_NORMAL:
            default: return "Regular sound settings";
        }
    }

    public static String message(Result r, int profile) {
        switch (r) {
            case OK: return "Sound: " + getProfileName(profile);
            case NO_ACCESS: return "Allow Do Not Disturb access for Pixel Controls to change sound profiles";
            default: return "Android didn't allow the change; open Pixel Controls and try again";
        }
    }
}
