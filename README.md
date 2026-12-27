# DB Music for Android

The Android version of DB Music (iPhone DB Music 4.1.0), in Kotlin and Jetpack Compose.

- Every push builds `DBMusic.apk` on GitHub Actions and publishes it as a release.
- The app checks this repo's latest release, tells you when a new build is out, downloads it and opens the installer.
- Türkçe and English (Settings → Language). Favorites use the 8-point star.

Download: [latest release](https://github.com/vagres91/db-music-android/releases/latest)

The signing key in `signing/` must stay the same, or Android refuses to install updates over the old app.
