# PhoneBond implementation status

Updated: 2026-12-13

| Area | Status | Evidence / next gate |
|---|---|---|
| ZIP/repository audit | Complete | All 23 ZIP files match repository baseline; only the repo autopilot workflow is absent |
| Android app shell | Implemented, unbuilt | Compose dashboard, notification access onboarding, app/category controls, local history |
| Notification capture | Implemented, uninstrumented | Android `NotificationListenerService`; requires Android settings grant and explicit app/category selection |
| Local storage | Implemented, uninstrumented | Room + SQLCipher, Android Keystore-protected Tink keysets and database key |
| Device identity/crypto | Core-tested | Tink 1.15.0 P-256 hybrid encryption and ECDSA signatures; 16 core test cases pass |
| QR codec/pairing core | Core-tested | QR offer format, expiring 32-byte token, atomic in-process claim, confirmation, cancellation and revocation |
| QR UI/device management | Not implemented | No app pairing/scanning, peer management, or revoke UI |
| Supabase schema/functions | Authored, not deployed | Pair/device/message schema, RLS, atomic token claim/fingerprint confirmation, rate limits and relay functions |
| Device registration | Authored, backend-unverified | User-triggered Android registration; device credential encrypted locally and hash stored server-side |
| Outbound synchronization | Partial | Room queue, encrypted envelope upload, retries, WorkManager fallback; notification listener does not enqueue outbound messages |
| Inbound synchronization | Not implemented | No ciphertext decrypt/store/notify pipeline; worker intentionally does not acknowledge fetched messages |
| FCM | Partial | Data-only wake-up receiver; no configured Firebase project or backend sender |
| Android build | Not verified | CI attempted; last observed SDK setup failed, and no APK/AAB artifacts exist |
| Gradle test task | Not run | Core tests were compiled and executed directly with Kotlin 2.0.21/JDK 17 |
| Physical-device tests | Not run | Requires two Android devices and actual permission/pairing flows |
| Release signing | Not configured | No signing key/password; release AAB, if built, is unsigned |

## Executed verification

- 16 core JUnit tests passed: OTP, notification classification/filter/dedup, encryption/signature, tamper rejection, expiry/replay, fingerprints, and pairing lifecycle.
- TOML/XML parsing and prohibited-permission checks passed.
- Android build has not succeeded. GitHub Actions run `49166332742` failed at Android SDK setup before Gradle ran; no package artifacts were generated.
- Supabase migrations/functions and Android Keystore/SQLCipher require deployment/instrumentation verification.

## External setup required

- Supabase URL, anon key, deployed migrations and Edge Functions; service-role key only as a server-side Edge Function secret.
- Firebase project, ignored `app/google-services.json`, FCM sender configuration.
- Android SDK 35 and reachable Google Maven artifacts to run local builds.
- Release keystore/signing secrets only if signed release publishing is needed.
