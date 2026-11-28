# Hop

A small London transport app for the Galaxy Fame GT-S6810P (Android 4.1.2), in the spirit of a city transit planner. It uses live data from the TfL Unified API (no key needed).

- **Plan a trip:** from your location (or anywhere you type) to a station, stop, postcode or place. Shows routes with times, changes, fares and disruptions. Tap a route for step-by-step details. The star saves the destination, and saved places appear on the home screen for one-tap directions.
- **Live times:** nearby stops or search, then live departures that refresh every 30 s. Star a stop to keep it.
- **Line status:** Tube, Elizabeth line, Overground, DLR and tram. Tap a line for the reason.

## Why Conscrypt is bundled

TfL's servers only accept TLS ciphers (GCM/CHACHA) that Android 4.1 doesn't have. The app ships Conscrypt (BoringSSL) and uses it for every HTTPS call, so it doesn't rely on the phone's TLS at all. Certificates are checked against the phone's store first, then against the roots in `res/raw/roots.pem`.

If a connection fails, the error screen prints the exact exception in small grey text. That is what to send back if it ever breaks.

## Build

    export JAVA_HOME=/opt/homebrew/opt/openjdk@17
    export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
    gradle assembleDebug

The APK is written to `app/build/outputs/apk/debug/app-debug.apk` (and copied to `~/Downloads/hop.apk`).

## Install on the phone

1. On the phone, open Settings > Developer options and tick **USB debugging**. (On 4.1 the menu is visible by default.)
2. Plug it into the Mac and run `adb install -r ~/Downloads/hop.apk`. Android 4.1 has no "allow this computer" prompt.
3. Make sure Settings > Date and time is set to automatic. A wrong clock breaks HTTPS.
4. Turn on GPS (Settings > Location services) for "My location" and "Stops near me".

## Tested

The app was tested on an Android 11 emulator set to the Fame's 320x480 mdpi screen, with every network call going through the bundled Conscrypt. It has not yet run on real Android 4.1 hardware. Lint reports no APIs newer than 4.1, and Conscrypt's native library only weakly links `getauxval` (absent on 4.1), so it should load.

## Updates

`./release.sh "What changed"` bumps the version, builds, pushes and publishes a GitHub release with the APK attached. Hop checks for a newer release when it opens (at most every 6 hours) and from Settings > Check for updates, then downloads and installs it.
