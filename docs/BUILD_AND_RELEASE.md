# Build and release

## Debug build

Requirements:

- JDK 17
- Android SDK API 35
- Android SDK Build Tools
- AndroidX/Google Maven access

For local builds, first copy `secrets.properties.example` to ignored
`secrets.properties` and set `SUPABASE_URL` and `SUPABASE_ANON_KEY`. The build
fails if the URL is not `https://<20-character-project-ref>.supabase.co` or the
public anon key is empty. Never add `SUPABASE_SERVICE_ROLE_KEY` to Android
configuration.

Run:

```sh
./gradlew testDebugUnitTest assembleDebug
```

No APK or AAB should be claimed until Gradle succeeds. The output is in `app/build/outputs/apk/debug/`.

The `PhoneBond APK build` workflow reads only the `SUPABASE_URL` and
`SUPABASE_ANON_KEY` repository Actions secrets. It validates them, writes an
ignored root-level `secrets.properties`, runs unit tests/build, verifies the APK
signature, confirms both configured public values are embedded without printing
them, and uploads only the APK. The properties file is not an artifact. If a
secret is missing, the workflow reports its name and stops before Gradle.
GitHub Actions secrets must be added by a repository administrator under
**Settings → Secrets and variables → Actions**.

Successful build verification proves the configured values were embedded, not
that a live Supabase project is deployed or device registration succeeds.
Deploy the backend and perform on-device registration separately.

## Release

Create a release keystore outside the repository and provide signing properties through protected environment variables or `~/.gradle/gradle.properties`. Never commit JKS/keystore files or passwords.

Run:

```sh
./gradlew bundleRelease
```

The release AAB is in `app/build/outputs/bundle/release/`.
