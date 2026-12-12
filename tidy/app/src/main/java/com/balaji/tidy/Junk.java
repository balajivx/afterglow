package com.balaji.tidy;

import android.os.Environment;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Leftovers in shared storage (needs All files access): installer files (.apk) already used, thumbnail caches
 * (rebuilt by the gallery when needed), empty folders, and big files not touched in 3 months. App-private
 * folders (Android/data, Android/obb) are out of reach and skipped. Blocking: call off the main thread.
 */
final class Junk {
    static final long BIG = 100L << 20, OLD = 90 * Scan.DAY;

    final List<File> apks = new ArrayList<>(), thumbs = new ArrayList<>(), empty = new ArrayList<>(), bigOld = new ArrayList<>();
    long apkBytes, thumbBytes;
    private int seen;

    static Junk run() {
        Junk j = new Junk();
        if (!Environment.isExternalStorageManager()) return null;
        j.walk(Environment.getExternalStorageDirectory(), 0, System.currentTimeMillis());
        j.bigOld.sort((a, b) -> Long.compare(b.length(), a.length()));
        return j;
    }

    /** Returns whether [dir] holds anything (so empty parents count as empty too). */
    private boolean walk(File dir, int depth, long now) {
        File[] files = dir.listFiles();
        if (files == null) return true; // unreadable: leave it alone
        boolean any = false;
        for (File f : files) {
            if (++seen > 200_000) return true;
            String name = f.getName();
            if (f.isDirectory()) {
                if (depth == 1 && dir.getName().equals("Android") && (name.equals("data") || name.equals("obb"))) {
                    any = true;
                    continue;
                }
                if (name.equals(".thumbnails")) {
                    thumbs.add(f);
                    thumbBytes += size(f);
                    any = true;
                    continue;
                }
                boolean holds = depth < 12 ? walk(f, depth + 1, now) : true;
                if (!holds && depth > 0 && !name.startsWith(".")) empty.add(f);
                any |= holds;
            } else {
                any = true;
                if (name.toLowerCase().endsWith(".apk")) {
                    apks.add(f);
                    apkBytes += f.length();
                } else if (f.length() > BIG && now - f.lastModified() > OLD) {
                    bigOld.add(f);
                }
            }
        }
        return any;
    }

    static long size(File f) {
        if (f.isFile()) return f.length();
        long n = 0;
        File[] l = f.listFiles();
        if (l != null) for (File x : l) n += size(x);
        return n;
    }

    /** Deletes files and folders; returns bytes freed. */
    static long delete(List<File> files) {
        long freed = 0;
        for (File f : files) freed += remove(f);
        return freed;
    }

    private static long remove(File f) {
        long n = 0;
        if (f.isDirectory()) {
            File[] l = f.listFiles();
            if (l != null) for (File x : l) n += remove(x);
            f.delete();
            return n;
        }
        long len = f.length();
        return f.delete() ? len : 0;
    }
}
