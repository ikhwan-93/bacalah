# Bacalah

This repository holds the Bacalah backend: a shared Kotlin Multiplatform module, `core`, that serves the Bacalah manga reader app on Android and iOS. The app reads from [MangaDex](https://mangadex.org/), with adult content hidden by default (it can be switched on in settings).

Verification commands:

- `.\gradlew.bat :core:jvmTest` — runs all unit tests; no network needed.
- `.\gradlew.bat :core:compileAndroidMain` — checks that the shared code compiles for Android.
- `.\gradlew.bat :core:jvmTest --tests "*LiveSmokeTest*" -Psmoke=true` — optional live check against the real MangaDex API; needs network.
