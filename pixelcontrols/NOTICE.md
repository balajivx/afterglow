# Notices

- **HaGeZi DNS Blocklists** (Multi PRO), bundled as `app/src/main/assets/blocklist.txt` and fetched by
  "Update blocklist now". Copyright HaGeZi, GPL-3.0: https://github.com/hagezi/dns-blocklists
- The OTT ad packs in `AdblockDefaults.java` were picked from domains blocked by HaGeZi Pro++/Ultimate,
  AdGuard DNS filter, StevenBlack hosts and GoodbyeAds (Nov 2026).
- **Gradle Wrapper** (`gradle/wrapper/gradle-wrapper.jar`, `gradlew`): Apache License 2.0, Gradle Inc.

## Bank mode libraries
- libadb-android (https://github.com/MuntashirAkon/libadb-android), used under Apache-2.0.
- spake2-java / spake2-c (https://github.com/MuntashirAkon/spake2-java), LGPL-3.0. libspake2.so is rebuilt from the
  unmodified source in native/spake2-src with native/build_spake2.sh (16 KB page aligned); you may rebuild and replace
  it the same way.
- Conscrypt (https://github.com/google/conscrypt), Apache-2.0.
