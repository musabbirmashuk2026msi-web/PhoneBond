# Build and release

## Debug build

Requirements:

- JDK 17
- Android SDK API 35
- Android SDK Build Tools
- AndroidX/Google Maven access

Run:

```sh
./gradlew testDebugUnitTest assembleDebug
```

No APK or AAB should be claimed until Gradle succeeds. The output is in `app/build/outputs/apk/debug/`.

The `Android build verification` GitHub Actions workflow runs unit tests, builds the debug APK and unsigned release AAB, verifies the APK signature with `apksigner`, and uploads both as `phonebond-android-builds` for 14 days after a successful run. AAB signing remains a separate release-key configuration step.

The last successful run is [49167233137](https://github.com/musabbirmashuk2026msi-web/PhoneBond/actions/runs/49167233137), built from commit `7589518`. Download its APK/AAB from the workflow's **Artifacts** section. The debug APK is 36,529,541 bytes, package `com.phonebond`, version `0.1.0` (versionCode `1`); SHA-256: `6878cddb4e5edfad6c969626185fa1db6838e6d008793ccf174f31801f25da60`. This is a preliminary build and predates the QR-pairing and bidirectional-sync integration now on `main`; it is not evidence that the current source builds. The AAB is unsigned and is not ready for Play Store submission.

The current source has not yet been built. Local Gradle dependency resolution is blocked by unavailable Google Maven DNS, and GitHub's workflow dispatch currently rejects the configured `workflow_dispatch` trigger. Do not distribute the earlier APK as a current or production-ready PhoneBond release.

## Release

Create a release keystore outside the repository and provide signing properties through protected environment variables or `~/.gradle/gradle.properties`. Never commit JKS/keystore files or passwords.

Run:

```sh
./gradlew bundleRelease
```

The release AAB is in `app/build/outputs/bundle/release/`.
