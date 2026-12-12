package com.balaji.tidy;

import android.os.Environment;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * WhatsApp (and WhatsApp Business, Telegram) media on the phone, by kind: videos, photos, documents, voice notes,
 * audio, GIFs, stickers. Per kind: everything, the part older than 3 months, and your own sent copies (the
 * "Sent" folder: the copy that went out, the chat keeps a thumbnail). Needs All files access (Android/media).
 * Usually the biggest clutter, and it's also what makes a WhatsApp chat backup big and slow. Blocking.
 */
final class ChatMedia {
    static final long OLD = 90 * Scan.DAY;

    static final class Kind {
        final String app, name;
        final List<File> all = new ArrayList<>(), old = new ArrayList<>(), sent = new ArrayList<>();
        long allBytes, oldBytes, sentBytes;
        Kind(String app, String name) { this.app = app; this.name = name; }
    }

    final List<Kind> kinds = new ArrayList<>();
    long total;

    private static final String[][] WHATSAPP = {
            {"Videos", "Video"}, {"Photos", "Images"}, {"Documents", "Documents"}, {"Voice notes", "Voice Notes"},
            {"Audio", "Audio"}, {"GIFs", "Animated Gifs"}, {"Stickers", "Stickers"}, {"Video notes", "Video Notes"}};
    private static final String[][] TELEGRAM = {
            {"Videos", "Telegram Video"}, {"Photos", "Telegram Images"}, {"Documents", "Telegram Documents"},
            {"Audio", "Telegram Audio"}};

    static ChatMedia run() {
        if (!Environment.isExternalStorageManager()) return null;
        ChatMedia m = new ChatMedia();
        String root = Environment.getExternalStorageDirectory().getPath();
        long now = System.currentTimeMillis();
        m.app("WhatsApp", new File(root, "Android/media/com.whatsapp/WhatsApp/Media"), "WhatsApp ", WHATSAPP, now);
        m.app("WhatsApp Business", new File(root, "Android/media/com.whatsapp.w4b/WhatsApp Business/Media"), "WhatsApp Business ", WHATSAPP, now);
        m.app("Telegram", new File(root, "Android/media/org.telegram.messenger/Telegram"), "", TELEGRAM, now);
        m.app("Telegram", new File(root, "Telegram"), "", TELEGRAM, now);
        return m;
    }

    private void app(String app, File media, String prefix, String[][] kinds, long now) {
        if (!media.isDirectory()) return;
        for (String[] k : kinds) {
            File dir = new File(media, prefix + k[1]);
            if (!dir.isDirectory()) continue;
            Kind kind = new Kind(app, k[0]);
            walk(kind, dir, false, now, 0);
            if (kind.allBytes > 0) {
                this.kinds.add(kind);
                total += kind.allBytes;
            }
        }
        this.kinds.sort((a, b) -> Long.compare(b.allBytes, a.allBytes));
    }

    private void walk(Kind k, File dir, boolean sent, long now, int depth) {
        File[] files = dir.listFiles();
        if (files == null || depth > 4) return;
        for (File f : files) {
            if (f.isDirectory()) {
                walk(k, f, sent || f.getName().equals("Sent"), now, depth + 1);
            } else if (!f.getName().startsWith(".nomedia")) {
                long len = f.length();
                k.all.add(f);
                k.allBytes += len;
                if (now - f.lastModified() > OLD) { k.old.add(f); k.oldBytes += len; }
                if (sent) { k.sent.add(f); k.sentBytes += len; }
            }
        }
    }
}
