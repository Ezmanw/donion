# Skink

A Material 3 Expressive, Gecko-based browser: Android app (GeckoView) + a Firefox desktop theme, with one importer
for cookies and bookmarks from Chrome, Edge, Brave, Opera, Vivaldi, Firefox and friends.

    android/          Kotlin + Jetpack Compose (not Flutter) on GeckoView, UI modelled on the Opera screenshots
    desktop/theme/    userChrome/userContent CSS, user.js, policies.json, cross-platform installer (normal Firefox layout)
    tools/browser_import/   the importer (Python, tested)

## Status, honestly
| Part | State |
|---|---|
| Importer | 17 pytest tests pass (decryption round-trips, Firefox write + backup, JSON, HTML, cookies.txt, Firefox-as-source) |
| Desktop theme | CSS parses cleanly, installer tested (install, re-run, uninstall restore). **Never rendered in a real Firefox**, so expect small selector fixes |
| Android app | **Written but not compiled.** The build sandbox couldn't reach Google/Maven/Mozilla repos. URL/import logic was compiled and tested on a plain JVM; Compose/GeckoView code was reviewed by hand only. Expect a handful of compile fixes on the first build |

## Build the Android app
Easiest, no Android Studio: push this repo to GitHub and run the **Build Android APK** workflow (`.github/workflows`).
Or locally with JDK 17 and the Android SDK: `cd android && ./gradlew :app:assembleDebug`.
GeckoView is pinned loosely (`geckoview = "140.+"` in `android/gradle/libs.versions.toml`); pick an exact version from
maven.mozilla.org when you want a newer engine.

## What the Android app does
Opera-style start page (animated aurora, search pill, speed dial, recent), top title pill + bottom nav bar
(back, forward, home/search, tab count, menu), tab switcher with groups, private tabs, swipe-to-close and tab search,
address screen with suggestions + QR + voice, bookmarks/history, settings with import and dynamic colour, downloads,
long-press link menu, JS dialogs and `<select>`, fullscreen video, desktop-site toggle, default-browser intents.
Motion: M3 Expressive motion scheme, spring press feedback, staggered entrances, wavy loading indicator.

Not done yet: site permission prompts (camera, mic, location are denied), favicons (letter badges instead), find in
page, WebExtension install UI, Firefox Sync, password manager, news feed / live scores.
