# PhoneBond implementation status

Updated: 2026-12-15

## Status summary

The Android project contains core crypto, notification capture, QR pairing UI, device registration, and a bidirectional encrypted relay pipeline. PhoneBond is not production-ready: Supabase deployment, Firebase configuration, physical-device validation, and release signing are outstanding.

| Area | Status | Evidence / next gate |
|---|---|---|
| ZIP/repository audit | Complete | The 23 ZIP files matched the repository baseline |
| Android app shell | Implemented; earlier revision built | Compose dashboard and permission onboarding; latest pairing/sync changes remain unbuilt |
| Notification capture | Implemented; device-unverified | `NotificationListenerService`, app/category filtering, OTP classification and deduplication |
| Local storage | Implemented; device-unverified | Room + SQLCipher and Keystore-protected local keys |
| Device identity/crypto | Core-tested on earlier revision | Tink 1.15.0 hybrid encryption and signatures; current app integration is unbuilt |
| QR pairing/device management | Implemented in source; unbuilt | QR offer/scan, expiry, cancellation, fingerprint confirmation, persistence and revocation |
| Supabase schema/functions | Authored; live deployment unverified | Apply all three migrations in lexical order and deploy all eleven functions listed in `docs/SUPABASE_SETUP.md`; no project deployment was performed |
| Android Supabase configuration | Enforced in source/workflow | CI requires `SUPABASE_URL` and `SUPABASE_ANON_KEY`, validates the HTTPS project URL, writes ignored `secrets.properties`, and verifies both configured values are embedded in the APK without logging them |
| Registration diagnostics | Implemented in source | Distinguishes missing/invalid config, network failures, HTTP status, and allowlisted backend error codes without displaying credentials |
| Outbound synchronization | Implemented in source; unbuilt | Listener filters, encrypts per peer, and queues ciphertext for relay |
| Inbound synchronization | Implemented in source; unbuilt | Relay fetch, sender/signature/expiry/replay checks, local filtering, history, remote presentation and acknowledgement |
| Offline/background behavior | Partial; unverified | Encrypted local queue and WorkManager retry; Android/OEM delivery is best effort |
| FCM | Partial | Wake-up receiver exists; no Firebase project or backend sender configured |
| Android build | Blocked: required Actions secrets are missing | Workflow run `49480128162` stopped before Gradle and reported missing `SUPABASE_URL` and `SUPABASE_ANON_KEY`; no APK was built or uploaded |
| Automated tests | Earlier core tests only | 16 core test cases passed on the earlier revision; no test result covers pairing/sync integration changes |
| Physical-device tests | Not run | Requires two Android devices, deployed backend and runtime permission/pairing flows |
| Release signing | Not configured | No release keystore/passwords; previous AAB was unsigned |

## Verification actually performed

- On the earlier revision, 16 core JUnit cases passed for OTP detection, classification/filtering/deduplication, encryption/signature, tamper rejection, expiry/replay, fingerprints and pairing lifecycle.
- GitHub Actions run `49167233137` successfully ran unit tests, `assembleDebug` and `bundleRelease` from commit `7589518`.
- That APK/AAB predates the QR UI and bidirectional synchronization integration and must not be used as evidence that the current source builds.
- Current source now has unit coverage for HTTPS Supabase project URL validation. CI runs `testDebugUnitTest`, builds the debug APK, verifies its signature, and compares embedded values against the configured Actions secrets without printing those values.
- Workflow run `49480128162` verified that both `SUPABASE_URL` and `SUPABASE_ANON_KEY` are currently unavailable to the build. It failed before generating `secrets.properties` or running Gradle, and uploaded no artifact.
- The Supabase function source was reviewed: `register-device` requires a syntactically valid device token, hashes it, creates the user/device on first registration, and only updates an existing unrevoked device when the credential hash matches. The endpoint returns safe error codes for client handling.
- No live Supabase project was accessed. The migrations and Edge Functions have not been verified as deployed, and no on-device registration has been performed.
- Repository secret listing is not authorized in this session; the workflow itself confirmed both required values are absent without displaying any values.
- No Supabase deployment, instrumentation tests, two-device tests, or release-signing verification has been performed.

## External setup required

- Add repository Actions secrets `SUPABASE_URL` and `SUPABASE_ANON_KEY`; then rerun the `PhoneBond APK build` workflow. Separately deploy the migrations and Edge Functions to a Supabase project. Keep the service-role key exclusively in server-side function secrets.
- Firebase project and ignored `app/google-services.json`, plus server-side FCM sender configuration. FCM is best-effort wake-up only.
- Reachable Google Maven and Android SDK API 35/Build Tools to build locally.
- Two Android devices for end-to-end permission, QR pairing, relay, recovery and notification validation.
- A release keystore and protected signing properties only for a signed release.

## Previous build artifacts (not current source)

The previous successful run is [49167233137](https://github.com/musabbirmashuk2026msi-web/PhoneBond/actions/runs/49167233137), built from commit `7589518`. Its artifact is available from the run's **Artifacts** section and contains a debug APK (36,529,541 bytes; SHA-256 `6878cddb4e5edfad6c969626185fa1db6838e6d008793ccf174f31801f25da60`) and unsigned release AAB. APK manifest inspection confirms package `com.phonebond`; its source build configuration is version `0.1.0` / versionCode `1`, debug. This APK does **not** include the newer pairing and bidirectional synchronization implementation. Do not treat it as a build of current `main` or as production-ready.
