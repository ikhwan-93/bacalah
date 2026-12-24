# Bacalah

Bacalah is a personal [MangaDex](https://mangadex.org/) manga reader for Android and iOS. Adult content is hidden by default and can be toggled in Settings.

## Repository layout

- `core/` - shared Kotlin Multiplatform module: MangaDex networking, SQLite database, library/progress/download repositories, backup import/export, shared labels and `AppContainer`, plus the `IosApi` bridge in `iosMain`.
- `app/` - Android app (Jetpack Compose + Material 3, Coil 3, `app.bacalah`, Min 28 / target 36).
- `ios/` - iOS 26 SwiftUI app (Liquid Glass, Manrope, bundle id `app.bacalah.ios`), generated from `ios/project.yml` by XcodeGen. See `ios/README.md`.
- `signing/` - committed Android release keystore and signing credentials. See `signing/README.md`.
- `docs/superpowers/specs/` - product and screen design specifications.

## Local build and verification (Windows)

Run these from the repository root (JDK 21+ required):

```powershell
.\gradlew.bat :core:jvmTest                    # shared unit tests (no network needed)
.\gradlew.bat :core:compileAndroidMain         # shared Android compile check
.\gradlew.bat :app:assembleDebug               # Android debug APK
.\gradlew.bat :app:testDebugUnitTest           # Android app unit tests
.\gradlew.bat :app:assembleRelease             # signed Android release APK
```

Release APKs are signed with `signing/bacalah-release.jks` (`signing/signing.properties`). This public personal key is committed on purpose so every CI and local release build can update an existing sideloaded install without uninstalling first. Read `signing/README.md` for the security tradeoff and key-rotation steps.

Optional live MangaDex check (hits the real API, needs network):

```powershell
.\gradlew.bat :core:jvmTest --tests "*LiveSmokeTest*" -Psmoke=true
```

**iOS** builds only on macOS with Xcode 26 (`brew install xcodegen`, `cd ios && xcodegen generate`, then `xcodebuild`; see `ios/README.md`). Windows cannot build iOS locally.

### iOS bridge note (no SKIE)

SKIE `0.10.16` does not support the pinned Kotlin `2.5.0` toolchain, so the SKIE plugin was removed. Kotlin `Flow`s cross into Swift through a hand-written listener bridge (`IosListener`, `CancelHandle`, `watchOnMain`) and the typed `IosApi` facade in `core/src/iosMain/kotlin/app/bacalah/core/IosBridge.kt`, while suspend functions and sealed types use the standard Kotlin/Native framework export. The full decision record is in `ios/README.md`.

## CI deliverables and installing on your phone

GitHub Actions runs the `build` workflow (`.github/workflows/build.yml`) on pushes (any branch), pull requests and manual dispatches (`workflow_dispatch`); every successful run uploads the deliverables below (use a run on `main` for release builds).
Open a run on GitHub -> **Actions** -> **build** and download the artifacts from the run summary.

### Android (`android-app` job -> `bacalah-android-apk`)

- Contains `Bacalah-0.1.0-release.apk`, signed with the committed release key so new CI APKs install over previous ones.
- Unzip the downloaded artifact and install `Bacalah-0.1.0-release.apk` directly on Android (allow install from unknown sources when prompted), or with `adb install -r Bacalah-0.1.0-release.apk`.
- `tests` (`:core:jvmTest`) and `android-app` are required green checks.

### iOS (`ios-app` job -> `bacalah-ios-ipa`)

- Contains `Bacalah-0.1.0-unsigned.ipa` (iOS 26.0+, iPhone). It is unsigned on purpose: SideStore signs it on-device with your own Apple ID.
- Install with [SideStore](https://sidestore.io/) (or AltStore / Sideloadly):
  1. Set up SideStore on your iPhone with your Apple ID and keep Wi-Fi/LocalDevVPN working as SideStore requires.
  2. Open the `Bacalah-0.1.0-unsigned.ipa` file on the phone (Files app or share sheet) and choose **Open in SideStore** -> **Install** (or SideStore -> **My Apps** -> **+** and pick the `.ipa`).
  3. SideStore signs and installs Bacalah. Re-sign/refresh within 7 days if you use a free Apple ID.
- `ios-compile` (`:core:linkIosSimulatorArm64 :core:linkIosArm64`) checks the Kotlin/Native iOS links.
- iOS screenshots run in a separate manual-only workflow (`.github/workflows/ios-screenshots.yml`, `workflow_dispatch` only, never on push): best effort, not a release gate, it boots a simulator and uploads `bacalah-ios-screenshots` with the four tab screenshots (`home.png`, `library.png`, `search.png`, `settings.png`).
