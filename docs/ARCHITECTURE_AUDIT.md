# PhoneBond architecture audit — initial findings

## Blocking corrections before production implementation

1. **Tink X25519 API stability:** Tink 1.15.0 contains `subtle.X25519`, but its source marks the API `@Alpha` and warns against production use. Do not ship a protocol built directly on this API. Replace raw X25519 calls with a supported, reviewed Tink HPKE/key-agreement API or another maintained, audited Android crypto library; preserve the authenticated pairing/SAS model. Tink's `XChaCha20Poly1305` implementation is present in 1.15.0, but the final implementation must use its public `Aead` interface and verify actual artifact signatures during compilation.
2. **OTP expiry arithmetic:** `postedAt + otpExpiryMinutes` is incorrect. Use `postedAt + otpExpiryMinutes * 60_000L`, with overflow-safe arithmetic and a bounded settings range.
3. **Pairing status API:** the specified nine Edge Functions do not define the initiator's polling/status operation. Add an authenticated `get-pairing-status` function (or explicitly extend an existing contract) returning responder identity/public key and both confirmation flags. Update the function count and deployment docs accordingly.
4. **Atomic pairing-token consumption:** token lookup, unused/expiry validation, and responder assignment must be one database transaction/RPC with row locking or a conditional update. Separate REST calls permit races.
5. **Key rotation protocol:** a one-way `KEY_ROTATED` event is insufficient. Define a staged protocol with proposed key version, peer acknowledgement, activation point, rollback/timeout behavior, and dual-version acceptance window. Never switch one peer's active key before the other can decrypt.
6. **Fingerprint scope:** deduplication must include source device identity (or be uniquely scoped by source device) so identical alerts from two phones do not collide.
7. **CameraX decoding:** consume `ImageProxy` crop rectangle, row stride, and pixel stride. A raw width/height-only Y plane API is not sufficient for all camera devices.
8. **Android API compatibility:** `BIOMETRIC_STRONG | DEVICE_CREDENTIAL` behavior varies by API level. Implement API-specific authenticators and fallback paths for API 26–29.
9. **Backend hardening:** impose request-body and ciphertext limits, per-device rate limits, strict UUID/base64 validation, bounded fetch sizes, immutable message metadata on conflict, and replay/idempotency checks. Do not store raw exception messages in queue rows or logs.
10. **SQL cleanup security:** pin `search_path` in `SECURITY DEFINER` functions, restrict function execution grants, and use a dedicated owner. Make message expiry and acknowledged retention configurable or remove the unused settings columns.

## Product and operational corrections

- A WorkManager periodic request has a minimum 15-minute interval and is not an always-on socket. FCM is best-effort wake-up; fallback polling can be delayed by Doze, OEM policy, Force Stop, revoked notification access, or absent Google Play Services.
- A Free Supabase project is not a production availability guarantee. Current listed Free allowances include 500 MB database per project and 500,000 Edge Function invocations; Free projects can pause after a week of low activity. Do not promise uninterrupted availability or auto-upgrade billing.
- Firebase Cloud Messaging is listed as a no-cost Firebase product. FCM delivery still depends on supported device services and network availability.
- `users` is a server-side pseudonymous ownership container, not an end-user login. Document that account recovery is unavailable unless a separate recovery mechanism is designed.
- The 20 hardware scenarios remain NOT RUN until exercised on physical devices/emulators and recorded with device/API/network details.

## Phase 1 status

- Root Gradle configuration and version catalog authored.
- App identity, package, manifest baseline, and adaptive icon authored.
- Core serializable domain models, redacting logger, OTP detector, and three requested unit tests authored.
- Local Kotlin smoke checks executed with the installed `kotlinc`: OTP detector 3/3 passed; SafeLogger redaction 3/3 passed. These are standalone smoke checks, not Gradle/JUnit test tasks.
- Static source audit executed: no prohibited SMS permissions, service-role key strings, AD_ID, or raw Android Log calls in current Android/core source; backup disabled verified.
- Gradle build/JUnit gates NOT RUN: this environment has no Gradle executable, Android SDK, or Android SDK Manager. Java 21 is installed; Java 17 is not verified.

## Repository audit update (2026-12-13)

- The only remote branch is `main`; the repository contains 24 tracked files and two commits. All 23 non-directory files in the supplied ZIP were compared byte-for-byte against `HEAD`; every file matches, with `.github/workflows/autopilot.yml` the sole tracked repository file absent from the ZIP. There was no unique ZIP source to merge.
- Before this update, `:app` had no Activity or launcher intent, did not enable Compose, and used `com.phonebond.app` instead of the requested package `com.phonebond`. The app now has a minimal Compose dashboard and corrected application ID.
- The dashboard states that notification access is not requested because no `NotificationListenerService` exists. There is intentionally no capture, storage, QR pairing, encryption, or network transport in the app yet.
- Added test-source-backed core rules for common notification categories, explicit package/category allowlists, sensitive OTP/banking exclusion by default, same-source suppression, and bounded in-memory duplicate detection. These are not connected to an Android listener or persistence layer.
- Implemented and locally executed 11 core JUnit cases for Tink-authenticated envelopes, replay/expiry protections, stable public identities, local AEAD, OTP detection, notification filtering, and duplicate guarding. Android instrumentation for Keystore and SQLCipher remains unexecuted.
- Added the official notification listener and explicit application allowlist. The listener has no SMS or accessibility permission and does not transmit notifications. Android build/instrumentation validation remains blocked until Google Maven and SDK dependencies are reachable.
- Implemented the in-memory pairing protocol and QR offer codec with single-use token hash checking, expiry, both-party confirmation, cancellation and revocation. Supabase atomic claim/status implementation remains pending.
- Added Supabase relay migrations and Edge Functions for device registration, encrypted send/fetch/acknowledgement and pair revocation. They remain undepoyed and untested until a Supabase project and service-role secret are supplied.
- Added a durable Room queue, periodic WorkManager fallback and data-only FCM wake-up. Android decryption/storage presentation for fetched envelopes remains a follow-up implementation gate.
- The sync worker does not acknowledge fetched messages. At this stage it only uploads eligible encrypted queue records; listener-to-queue encryption and remote processing are not wired, so bidirectional sync is not claimed.
- No Gradle wrapper, Android SDK, or Kotlin compiler is available in this environment. Builds and tests remain unverified.


## Phase 2 additions (2026-12-14)

- Added a pairing backend contract that explicitly includes `get-pairing-status`; this resolves the missing initiator polling operation in the original function list.
- Added a Supabase/PostgreSQL migration draft for pairing sessions and a single-use token claim RPC. Token lookup, expiry validation, and claim are performed under one row lock and one database transaction. The RPC pins `search_path`; direct table access is revoked from `anon` and `authenticated`, and execution is granted only to `service_role`.
- Migration is authored but NOT applied or tested against PostgreSQL. Add concurrency, expiry, cancellation, and role-permission integration tests before deployment.
- No cryptographic implementation was added: stable API selection and protocol review remain blocking gates.
