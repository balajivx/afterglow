# Tidy: a guided phone clean-up app (Pixel 9a first; any Android 10+ phone)

The user wanted to repeat the 2026-11-04 Pixel optimization themselves, chose "guided, no extra app" (no Shizuku):
a normal app can't restrict other apps or change system settings, so each tab lists what to act on and opens the
exact Settings page / uninstall prompt (a toast says what to tap there). Tabs: Unused (not opened 30+ days),
Background (foreground-service time >10 min in 24 h, or battery-unrestricted), Storage (one-tap clear-all-caches
via StorageManager.ACTION_CLEAR_APP_CACHE, needs All files access; junk: leftover .apk files, .thumbnails, empty
folders, big files untouched 90 days, each deleted only after a confirm), Security (not from Play Store, or with
accessibility / notification access / VPN / device admin), Health (uptime, battery, memory, updates, animation
scale, wireless debugging). "Keep" hides an app from Unused/Background (prefs "keep"). No internet permission.

    ./build.sh      # -> build/tidy.apk ; install with adb push + pm install (streamed install fails over Wi-Fi)

Plain Java, no libraries, UI built in code (dark, teal accent). Permissions: PACKAGE_USAGE_STATS (usage access,
granted by the user), QUERY_ALL_PACKAGES, REQUEST_DELETE_PACKAGES, MANAGE_EXTERNAL_STORAGE.

v2.0 (2026-11-24): cleaner UI (summary card: free / caches / unused / things to fix; tabs with counts; app icons;
section headings; filled/outlined pills). Tabs now Unused · Battery · Storage · Security · Health.
- Unused: "Select" → tick apps → Uninstall: Android's prompt for each in turn (ACTION_UNINSTALL_PACKAGE queue).
- Battery: Data hogs (Hogs.java: background Wi-Fi+mobile bytes per app, 24 h, >= 50 MB, NetworkStatsManager with usage
  access; tips per app, e.g. WhatsApp backup weekly/no videos) above the background apps.
- Storage: usage bar; Chat media (ChatMedia.java: WhatsApp, WA Business, Telegram under Android/media, by kind;
  delete older than 3 months / your Sent copies / all, after a confirm); leftovers; big old files; biggest caches.
- Health: Checks.java reads the real settings (mobile data always active, animation scale, wireless debugging,
  Wi-Fi/BT scanning, always-on display, restart age, storage): FIX first, "Looks good" list, ADVICE when Android
  won't let apps read a setting. Monthly reminder switch (Reminder.java JobService, off by default).
Not in git (no repo yet).
