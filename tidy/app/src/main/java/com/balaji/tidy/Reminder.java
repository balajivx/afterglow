package com.balaji.tidy;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.text.format.Formatter;

/**
 * Monthly tidy-up reminder (off unless turned on in the Health tab): once a month, one notification with how many
 * apps went unused and how much cache built up. Nothing else runs; nothing goes online.
 */
public class Reminder extends JobService {
    private static final int JOB = 41;
    private static final long MONTH = 30 * Scan.DAY;

    static boolean on(Context c) { return c.getSharedPreferences("tidy", MODE_PRIVATE).getBoolean("reminder", false); }

    static void set(Context c, boolean on) {
        c.getSharedPreferences("tidy", MODE_PRIVATE).edit().putBoolean("reminder", on).apply();
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (!on) { js.cancel(JOB); return; }
        js.schedule(new JobInfo.Builder(JOB, new ComponentName(c, Reminder.class))
                .setPeriodic(MONTH).setRequiresDeviceIdle(false).setPersisted(true).build());
    }

    @Override
    public boolean onStartJob(JobParameters p) {
        new Thread(() -> {
            try {
                Scan s = Scan.run(this);
                java.util.Set<String> keep = getSharedPreferences("tidy", MODE_PRIVATE).getStringSet("keep", new java.util.HashSet<>());
                long now = System.currentTimeMillis(), caches = 0;
                int unused = 0;
                for (Scan.App a : s.apps) {
                    caches += a.cacheBytes;
                    if (!keep.contains(a.pkg) && (a.lastUsed == 0 || now - a.lastUsed > MONTH)) unused++;
                }
                NotificationManager nm = getSystemService(NotificationManager.class);
                nm.createNotificationChannel(new NotificationChannel("reminder", "Monthly tidy-up", NotificationManager.IMPORTANCE_DEFAULT));
                PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
                nm.notify(1, new Notification.Builder(this, "reminder").setSmallIcon(android.R.drawable.ic_menu_delete)
                        .setContentTitle("Time for a tidy-up")
                        .setContentText(unused + " apps unused for a month · " + Formatter.formatShortFileSize(this, caches) + " of caches")
                        .setContentIntent(open).setAutoCancel(true).build());
            } finally {
                jobFinished(p, false);
            }
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters p) { return false; }
}
