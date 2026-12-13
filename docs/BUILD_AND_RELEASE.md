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

## Release

Create a release keystore outside the repository and provide signing properties through protected environment variables or `~/.gradle/gradle.properties`. Never commit JKS/keystore files or passwords.

Run:

```sh
./gradlew bundleRelease
```

The release AAB is in `app/build/outputs/bundle/release/`.
