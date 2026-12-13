# PhoneBond implementation plan

## Gradle modules (10 total)

| Module | Responsibility | Phase |
|---|---|---:|
| `:app` | Application composition root, manifest, Hilt, lifecycle, icons, release config | 1, 10 |
| `:core` | Serializable domain models, redacting logger, OTP detection | 1 |
| `:security` | Keystore wrapping, reviewed key agreement/AEAD, identity and biometric gate | 2 |
| `:database` | Room, SQLCipher, six entities/DAOs, converters | 2 |
| `:notification` | Notification listener, classification, local notification display | 3 |
| `:pairing` | QR encoding/scanning, authenticated pairing, SAS verification | 4–5 |
| `:backend` | TLS client, DTOs, Supabase schema and Edge Functions | 4–6 |
| `:messaging` | Data-only FCM wake-up | 7 |
| `:sync` | Encrypted queue, retries, pull/ack, WorkManager, connectivity and boot recovery | 8–9 |
| `:ui` | Material 3 navigation, ViewModels, 13 Compose screens | 10 |

## Database schema (5 server tables)

1. `users`: pseudonymous ownership container, no user login.
2. `devices`: public identity, key version, FCM token, hashed device token.
3. `device_pairs`: QR pairing lifecycle, expiry, confirmation flags, revocation.
4. `encrypted_messages`: short-lived ciphertext relay only.
5. `device_settings`: bounded retention and delivery settings.

All tables use RLS with direct `anon`/`authenticated` access revoked and explicit deny policies. Edge Functions use server-side service-role credentials only.

## Edge Functions (9 specified + 1 required correction)

1. `register-device`
2. `create-pairing`
3. `complete-pairing`
4. `confirm-pairing`
5. `get-pairing-status` — required addition: authenticated initiator polling contract missing from the original nine-function design.
6. `send-message`
7. `fetch-pending`
8. `ack-message`
9. `revoke-pair`
10. `cleanup-expired`

The original spec calls this nine functions, but a complete implementation needs ten unless polling is deliberately folded into another authenticated endpoint. Keep the count honest in deployment docs.

## UI screens (13)

1. Splash / 2. Welcome onboarding / 3. Permission explanation / 4. Dashboard / 5. QR create pairing / 6. Camera connect pairing / 7. Unified inbox / 8. OTP vault / 9. App filters / 10. Connected devices / 11. Privacy and security / 12. Background operation guide / 13. About.

## 12 delivery phases

1. Root Gradle, app identity/icons, core models/logger/OTP and unit tests.
2. Security and encrypted database.
3. Notification listener/classifier/poster.
4. Pairing QR codec and scanner.
5. Pairing manager and backend Android client contracts.
6. Supabase migration, RLS, Edge Functions, server-side FCM.
7. Firebase messaging integration.
8. Sync coordinator and durable outbound queue.
9. WorkManager, network monitor, boot recovery and retention.
10. Compose UI, ViewModels, Hilt composition root and app wiring.
11. Static security/policy audit and automated tests.
12. Documentation, signed release if credentials exist, final verification report.

## Verification policy

A test is marked PASS only after its command or device scenario actually runs. Environment-blocked tests are `NOT RUN — BLOCKED`, not passed. Hardware scenarios require physical Android devices or emulators and must include Android version, manufacturer, network conditions and evidence.
