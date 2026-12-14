# PhoneBond implementation status

Updated: 2026-12-14 (after pairing/sync hardening)

## Status summary

The Android project has core crypto, notification capture, QR pairing UI and a bidirectional encrypted relay pipeline in source. The pairing and synchronization changes after commit `7589518` have **not** been built or tested. PhoneBond is not production-ready: backend deployment, Firebase configuration, physical-device validation, and release signing are outstanding.

| Area | Status | Evidence / next gate |
|---|---|---|
| ZIP/repository audit | Complete | The 23 ZIP files matched the repository baseline |
| Android app shell | Implemented; earlier revision built | Compose dashboard and permission onboarding; latest pairing/sync changes remain unbuilt |
| Notification capture | Implemented; device-unverified | `NotificationListenerService`, app/category filtering, OTP classification and deduplication |
| Local storage | Implemented; device-unverified | Room + SQLCipher and Keystore-protected local keys |
| Device identity/crypto | Core-tested on earlier revision | Tink 1.15.0 hybrid encryption and signatures; current app integration is unbuilt |
| QR pairing/device management | Implemented in source; unbuilt | QR offer/scan, expiry, cancellation, fingerprint confirmation, persistence and revocation |
| Supabase schema/functions | Authored and hardened; not deployed | Pair/device/message migrations and Edge Functions include atomic claim, recipient-key validation, FCM-token hash registration and relay idempotency |
| Outbound synchronization | Implemented in source; unbuilt | Listener filters, encrypts per peer, and queues ciphertext for relay |
| Inbound synchronization | Implemented in source; unbuilt | Relay fetch, sender/signature/expiry/replay checks, local filtering, history, remote presentation and acknowledgement |
| Offline/background behavior | Partial; unverified | Encrypted local queue and WorkManager retry; Android/OEM delivery is best effort |
| FCM | Partial | Wake-up receiver exists; no Firebase project or backend sender configured |
| Android build | Latest source unverified | A successful build exists only for earlier commit `7589518`; current local resolution is blocked by unavailable Google Maven DNS, and recent GitHub runs produced no jobs |
| Automated tests | Earlier core tests only | 16 core test cases passed on the earlier revision; no test result covers pairing/sync integration changes |
| Physical-device tests | Not run | Requires two Android devices, deployed backend and runtime permission/pairing flows |
| Release signing | Not configured | No release keystore/passwords; previous AAB was unsigned |

## Verification actually performed

- On the earlier revision, 16 core JUnit cases passed for OTP detection, classification/filtering/deduplication, encryption/signature, tamper rejection, expiry/replay, fingerprints and pairing lifecycle.
- GitHub Actions run `49167233137` successfully ran unit tests, `assembleDebug` and `bundleRelease` from commit `7589518`.
- That APK/AAB predates the QR UI and bidirectional synchronization integration and must not be used as evidence that the current source builds.
- A build was attempted on the current checkout with JDK 17. Gradle could not resolve Android Gradle Plugin `8.7.2`; Google Maven could not be reached because DNS/network resolution is unavailable.
- Recent GitHub Actions runs for the newer source completed with failure and zero jobs; manual dispatch reports that the workflow does not have a `workflow_dispatch` trigger even though the default-branch file includes it. No current-source CI build or APK/AAB has been produced.
- No Supabase deployment, instrumentation tests, two-device tests, or release-signing verification has been performed.

## External setup required

- Supabase project URL and anon key; deploy the migrations and Edge Functions. Keep the service-role key exclusively in server-side function secrets.
- Firebase project and ignored `app/google-services.json`, plus server-side FCM sender configuration. FCM is best-effort wake-up only.
- Reachable Google Maven and Android SDK API 35/Build Tools to build locally.
- Two Android devices for end-to-end permission, QR pairing, relay, recovery and notification validation.
- A release keystore and protected signing properties only for a signed release.

## Previous build artifacts (not current source)

The previous successful run is [49167233137](https://github.com/musabbirmashuk2026msi-web/PhoneBond/actions/runs/49167233137), built from commit `7589518`. Its artifact is available from the run's **Artifacts** section and contains a debug APK (36,529,541 bytes; SHA-256 `6878cddb4e5edfad6c969626185fa1db6838e6d008793ccf174f31801f25da60`) and unsigned release AAB. APK manifest inspection confirms package `com.phonebond`; its source build configuration is version `0.1.0` / versionCode `1`, debug. This APK does **not** include the newer pairing and bidirectional synchronization implementation. Do not treat it as a build of current `main` or as production-ready.
