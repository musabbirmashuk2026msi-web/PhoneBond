# PhoneBond implementation status

Updated: 2026-12-13

| Area | Status | Evidence / next gate |
|---|---|---|
| Android project foundation | Authored | Compose launch activity, Android package `com.phonebond`, manifest, core module |
| Uploaded ZIP audit/integration | Complete | All 23 archive files match `HEAD` byte-for-byte; only the repository autopilot workflow is absent from the archive |
| OTP detector | Authored; standalone smoke-tested | 3/3 Kotlin smoke checks; Gradle/JUnit not run |
| Notification classification/filtering | Authored | Pure-core logic and focused test source; Gradle/JUnit not run |
| Duplicate notification guard | Authored | Source-scoped bounded in-memory expiry window and focused test source; Gradle/JUnit not run |
| Cryptography and device identity | Authored; core-tested | Tink 1.15.0 P-256 hybrid encryption and ECDSA P-256 signatures, authenticated envelope metadata, expiry and replay tests |
| Secure local database | Authored | SQLCipher 4.6.1 Room schema and Android Keystore-wrapped keysets/passphrase; Android build/run not executed |
| Notification listener capture | Authored | Official NotificationListenerService extraction, app allowlisting, sensitive-category opt-out, source dedupe and SQLCipher history persistence |
| Gradle wrapper | Authored | Gradle 8.10.2 wrapper scripts and properties added; Android AGP artifact resolution unavailable from this environment |
| Pairing session protocol | Authored; core-tested | QR offer codec, 32-byte single-use token, fixed SHA-256 token hash, expiry, claim, confirmation, cancellation and revocation |
| Supabase relay schema/functions | Authored; not deployed | PostgreSQL relay tables, RLS, idempotent enqueue RPC, registration, relay send/fetch/ack and revocation functions |
| Offline synchronization | Partial; not build-tested | SQLCipher Room queue, upload retry, 15-minute WorkManager fallback, data-only FCM wake-up; inbound decrypt/process/ack and outgoing enqueue are not wired |
| Android UI | Partial | Compose dashboard, notification access/app/category controls, local encrypted history; QR scan/generation and device management remain |
| Documentation | Authored | Security, privacy, pairing, backend, Firebase, Supabase, build, testing and troubleshooting guides present |
| APK/AAB generation | Not run | Workflow configured to build debug APK and release AAB, but no successful CI run/artifacts yet |
| Android build | Blocked in current shell | Google Maven DNS/TLS unavailable; GitHub Actions currently returns `action_required` without jobs |
| Redacted logger | Authored; standalone smoke-tested | 3/3 standalone checks |
| Static privacy policy checks | Passed for current source | No READ_SMS, RECEIVE_SMS, service-role key, AD_ID, or raw Android Log; backup disabled |
| Pairing data model | Drafted | SQL migration added in Phase 2; requires PostgreSQL integration tests |
| Atomic QR token claim | SQL authored | Not executed against Supabase/PostgreSQL; concurrency tests pending |
| Pairing status operation | Contract defined | `get-pairing-status` added to API contract; Edge Function not implemented |
| End-to-end encryption | Not implemented | Must choose stable supported crypto API and review protocol first |
| Notification listener / transport | Not implemented | Later phase |
| Supabase Edge Functions | Not implemented | Later phase |
| Android build | Not run | Current workspace lacks Gradle, a wrapper, and Android SDK |
| Hardware tests | Not run | Requires two Android devices and real notification access |
| GitHub repository | Existing | `musabbirmashuk2026msi-web/PhoneBond`; only branch `main` |

## Local verification environment

The available workspace has Java 27, but no Gradle executable/wrapper, Kotlin compiler, Android SDK/SDK Manager, ADB, Deno, or Supabase CLI. No Android build, Gradle test, Edge Function check, database migration, or hardware test is claimed as passing. The repo has 24 tracked files and no Android activity before this change; the Compose dashboard added here reports unavailable functionality accurately and does not request notification access automatically.

## Current worktree additions (2026-12-13)

- Added a launchable Compose dashboard that states notification access is not requested because the listener is not implemented.
- Corrected Android namespace and application ID to the requested `com.phonebond`.
- The app deliberately does not register a notification listener or claim to pair/synchronize. Its UI states that notification content is not captured, stored, or transmitted.
- Added pure-core app classification, explicit allow/exclude policy checks, OTP/banking exclusion by default, same-source suppression, and bounded source-scoped duplicate tracking. The listener and sync coordinator do not yet call these policies.
- The supplied ZIP was inspected in full. It is an exact subset of the checked-out baseline, with no unique implementation to integrate.
- Added a Tink 1.15.0 device identity implementation with P-256 ECIES/HKDF-SHA256/AES-GCM encryption, ECDSA P-256 signatures, canonical safety fingerprints, message expiry, replay hooks, authenticated associated data, and local AES-256-GCM data encryption. Private keysets are intended for AndroidKeysetManager/Android Keystore storage.
- Added a SQLCipher 4.6.1 Room database for notification history and an Android Keystore-wrapped SQLCipher passphrase. This storage implementation is authored but not build/instrumentation-tested.
- Executed 11 core JUnit tests under JDK 17/Kotlin 2.0.21: OTP, notification policy, duplicate guard, signed-envelope round trip, tamper rejection, expiry, replay, fingerprint stability, and local AEAD all passed.
- Added `PhoneBondNotificationListener` using Android's official notification access service. It extracts title/text/text-lines/app identity/timestamp/category and requires an explicit app allowlist. OTP and banking categories are excluded by default. No capture occurs until Android notification access and at least one app are both enabled.
- Added the app-selection and notification-access onboarding controls to the Compose dashboard. Notification access is opened only through Android's explicit Settings action.
- Android build and tests remain NOT RUN because the Android build toolchain is unavailable.
