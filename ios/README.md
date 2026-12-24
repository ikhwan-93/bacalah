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

## SKIE

The first CI run with SKIE 0.10.16 decides whether it supports Kotlin 2.5.0; the outcome is recorded below.

## Local checklist (CI concerns)

`./gradlew :core:linkDebugFrameworkIosSimulatorArm64` only works on a Mac with Xcode; Windows machines cannot run it.
