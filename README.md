# Bq sqwad AI

Generated Android Trusted Web Activity (TWA) project for **Bq sqwad AI**.

![App icon](app/src/main/ic_launcher-playstore.png)

## Project Summary

| Field | Value |
| --- | --- |
| App name | Bq sqwad AI |
| Short name | Bq sqwad AI |
| Package ID | `com.bqsqwad.ai.app` |
| Website URL | https://bqsqwadai.com/ |
| Verified host | bqsqwadai.com |
| Description | Seamless Access to Services & Products |
| Version code | 2 |
| Version name | 1.0.0 |
| Generated at | 2026-12-01 04:12:19 UTC |

## What This Project Contains

- Native Android wrapper for your website using Trusted Web Activity.
- App launcher icons generated from the uploaded logo.
- Manifest, strings, package ID, and TWA config updated from the builder form.
- GitHub Actions workflow to build signed release APK and Play Store AAB artifacts.
- Existing app signing key is provided to GitHub Actions through encrypted repository secrets.

## Download APK and AAB From GitHub Actions

1. Open this repository on GitHub.
2. Go to the **Actions** tab.
3. Open the latest **Build Android TWA (APK & AAB)** workflow run.
4. Download the artifacts:
   - `TWA-Release-APK` for direct APK testing.
   - `TWA-Release-AAB` for Google Play Console upload.

## Signing Details for This Existing App

This project is configured to sign the update with the existing app's keystore supplied in the builder. The keystore and credentials are saved in GitHub Actions secrets and are not printed in this README or included in the source repository.

The build workflow requires those existing signing secrets. It will stop with an error if they are missing; it will not silently sign this app with the builder's default key.

For local Android Studio builds, provide the same keystore and credentials through the `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` environment variables. Keep the keystore file private.

## App Version

The project uses version code **2** and version name **1.0.0**. For your first release, start with version code 1. For every Play Store update, increase the last version code shown in Play Console by one. Choose a user-friendly version name such as `1.0.1`.

## Domain Verification

Keep the existing website `assetlinks.json` association for this Play Store app. It must use the package name and SHA-256 certificate fingerprint associated with the app's Play App Signing certificate. Do not replace it with the builder's sample fingerprint.

The generated source intentionally does not include a replacement `assetlinks.json` for an existing app.

## Local Build Commands

```bash
./gradlew assembleRelease
./gradlew bundleRelease
```

Build outputs:

- APK: `app/build/outputs/apk/release/app-release.apk`
- AAB: `app/build/outputs/bundle/release/app-release.aab`
