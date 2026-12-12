package com.pixelcontrols.bank;

import android.content.pm.PackageManager;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;

/**
 * Bank mode's shell when there's no Wi-Fi: Shizuku, if the user started it (on Wi-Fi, earlier) and allowed Pixel
 * Controls. Shizuku runs commands as the same "shell" user as Wireless debugging, so the same commands work.
 * Shizuku can put itself away (it's always done last): the connection may end with it, which BankMode checks for.
 */
final class ShizukuShell implements BankMode.Sh {
    private static final String TAG = "BankMode";
    static final String PKG = "moe.shizuku.privileged.api";
    static final int REQUEST = 7701;

    /** Shizuku is running and Pixel Controls has its binder (sent when Shizuku starts or Pixel Controls is opened). */
    static boolean running() {
        try { return Shizuku.pingBinder(); } catch (Throwable t) { return false; }
    }

    static boolean allowed() {
        try { return running() && !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED; }
        catch (Throwable t) { return false; }
    }

    /** Running and allowed; waits a moment for the binder (it can arrive just after Pixel Controls starts). */
    static boolean ready() {
        for (int i = 0; i < 15 && !running(); i++) {
            try { Thread.sleep(200); } catch (InterruptedException e) { return false; }
        }
        return allowed();
    }

    /** Shows Shizuku's "Allow Pixel Controls?" prompt (once; Shizuku remembers the answer). */
    private static boolean asked;

    static void ask() {
        if (asked) return;   // once per app start: Shizuku's dialog must not pop up on every screen refresh
        try { if (running() && !allowed() && !Shizuku.shouldShowRequestPermissionRationale()) { asked = true; Shizuku.requestPermission(REQUEST); } }
        catch (Throwable t) { Log.w(TAG, "Shizuku permission request failed", t); }
    }

    @Override
    public String run(String cmd, int seconds) throws Exception {
        // Shizuku.newProcess is hidden in API 13 (Shizuku prefers user services); it's still there and does exactly this.
        java.lang.reflect.Method m = Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
        m.setAccessible(true);
        Process p = (Process) m.invoke(null, new String[]{"sh", "-c", cmd + " 2>&1"}, null, null);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Thread reader = new Thread(() -> {
            try (InputStream in = p.getInputStream()) {
                byte[] buf = new byte[8192];
                for (int n; (n = in.read(buf)) > 0; ) synchronized (out) { out.write(buf, 0, n); }
            } catch (Exception ignored) { }
        });
        reader.start();
        // Shizuku's process breaks Process.waitFor(time) (its exitValue throws a different exception): wait on a thread.
        final boolean[] exited = {false};
        Thread waiter = new Thread(() -> { try { p.waitFor(); exited[0] = true; } catch (Exception ignored) { } });
        waiter.start();
        waiter.join(TimeUnit.SECONDS.toMillis(seconds));
        boolean done = exited[0];
        reader.join(1000);
        String r;
        synchronized (out) { r = out.toString("UTF-8").trim(); }
        if (!done) { p.destroy(); throw new Exception("\"" + cmd + "\" didn't finish in " + seconds + " s"); }
        Log.i(TAG, "shizuku$ " + cmd + " -> " + r.replace('\n', ' '));
        return r;
    }

    @Override public void close() { }
}
