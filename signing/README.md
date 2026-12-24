# Bacalah Android release signing key

`bacalah-release.jks` is the release signing keystore for the Bacalah Android app, and
`signing.properties` holds its credentials (`storePassword`/`keyPassword` = `bacalah-local`,
`keyAlias` = `bacalah`).

## Why this key is committed to the repository

This is a **public personal signing key**, not a secret protecting a commercial Play Store listing.
Bacalah is a personal app distributed by sideloading the release APK built by CI (artifact
`bacalah-android-apk` / `Bacalah-0.1.0-release.apk`) rather than publishing to Google Play.

Android only allows an existing app install to be updated in place when the new APK is signed with
the **same** signing key. If CI generated a fresh debug/ephemeral key on every run, every CI-built
APK would fail to install over a previously sideloaded copy (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`)
and users would have to uninstall (losing local app data) before every update. Committing one fixed
keystore lets every local and GitHub Actions release build produce update-compatible APKs without
configuring repository secrets.

## Security tradeoff (read this honestly)

- **Anyone who clones this repository has the private key and passwords and can sign an APK that
  Android will accept as a genuine update to Bacalah** (signed with this key, with the same
  `applicationId`).
- For a personal sideloaded app installed only from builds you trigger yourself, that risk is
  accepted deliberately: there is no Play Store listing or paid entitlement to protect, and the
  worst case is a maliciously signed update reaching someone who sideloads an untrusted APK anyway.
- Do **not** reuse this keystore or password for any other app, a Play Store upload key, or any
  distribution where other parties' trust in the signing identity matters. For that model, keep the
  keystore out of git and inject `storeFile`/`storePassword`/`keyAlias`/`keyPassword` from CI
  secrets instead.

## Certificate fingerprint

- Alias: `bacalah`
- Key: RSA 2048, self-signed certificate (`CN=Bacalah, O=Bacalah, C=ID`), validity 10,000 days
- SHA-256: `39:41:41:85:0C:C0:C1:E0:81:1D:1A:E8:44:04:CE:77:58:FC:0A:A0:B6:83:EB:33:B5:4C:2D:FB:79:F0:52:85`

## How to rotate the key

Rotating the signing key **breaks update compatibility**: Android rejects an update signed with a
different key, so existing sideloaded installs must **uninstall the old app and reinstall the new
APK** (losing local app data unless backed up/exported first).

1. Generate a new keystore (replace the file in place or pick a new filename), using a JDK 21+
   `keytool`:
   ```sh
   keytool -genkeypair -v -keystore signing/bacalah-release.jks \
     -storepass <new-store-password> -keypass <new-key-password> \
     -alias bacalah -keyalg RSA -keysize 2048 -validity 10000 \
     -dname "CN=Bacalah, O=Bacalah, C=ID"
   ```
2. **Update `signing/bacalah-release.jks` and `signing/signing.properties` together in the same
   commit** so the keystore path, passwords and alias always match what Gradle loads. Never commit
   one without the other (CI builds straight from the committed files).
3. Record the new certificate SHA-256 in this README:
   ```sh
   keytool -list -v -keystore signing/bacalah-release.jks -storepass <new-store-password> -alias bacalah
   ```
4. Commit and push; download the CI `bacalah-android-apk` artifact (or build locally with
   `./gradlew :app:assembleRelease`). Verify it with `apksigner verify --print-certs`.
5. On every device running a previous build: **uninstall Bacalah first, then install the new APK**
   (`adb uninstall app.bacalah && adb install Bacalah-0.1.0-release.apk`). Direct `adb install -r`
   will fail with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`.
