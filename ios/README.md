# Bacalah for iOS

A SwiftUI app that links the shared `core` module as a static `Core.framework`
(built from `core/build.gradle.kts` for `iosArm64` and `iosSimulatorArm64`).

## Build

The Xcode project is generated, not committed:

```sh
brew install xcodegen
cd ios && xcodegen generate
xcodebuild -project Bacalah.xcodeproj -scheme Bacalah -configuration Release \
  -destination 'generic/platform=iOS' -derivedDataPath build \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY="" build
```

The `Build Core framework` pre-build script runs
`./gradlew :core:embedAndSignAppleFrameworkForXcode`, so Gradle and a JDK 21 are required.

CI builds the unsigned `Bacalah-0.1.0-unsigned.ipa` in the `ios-app` job of
`.github/workflows/build.yml` and uploads it as the `bacalah-ios-ipa` artifact.

## Decision: flows cross through a hand-written bridge, not SKIE

On 2026-12-24 the `ios-app` CI run with SKIE `0.10.16` failed with
`SKIE 0.10.16 does not support Kotlin 2.5.0`. That was the newest SKIE release
available, so the plugin was removed; Kotlin, AGP and Gradle stay pinned.

Every flow reaches Swift through `core/src/iosMain/kotlin/app/bacalah/core/IosBridge.kt`
(`IosListener`, `CancelHandle`, `watchOnMain`) and the typed `IosApi` facade built on it.
Suspend functions and sealed types come from the standard Kotlin/Native framework export.
The bridge stays even if a later SKIE release supports the toolchain. This decision is
not revisited.

## Local checklist (CI concerns)

`./gradlew :core:linkDebugFrameworkIosSimulatorArm64` only works on a Mac with Xcode; Windows machines cannot run it.
