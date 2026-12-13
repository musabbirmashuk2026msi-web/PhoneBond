# PhoneBond

**Two Phones. One Connected Experience.**

PhoneBond is an Android-to-Android notification synchronization app in early development. The Android application launches into a Compose status dashboard. It does not yet request notification access or capture, store, or synchronize notifications.

## Current implementation status

This is an in-progress engineering workspace, not a complete app and not production-ready.

- **Implemented:** Android/Compose launch activity, explicit feature-status display, core domain models, SafeLogger, OTP detection, notification classification/filter rules, duplicate guarding, and unit-test source.
- **Backend draft only:** Pairing contract and PostgreSQL migration for atomic single-use pairing-token claims. Neither has been deployed or integration-tested.
- **Listener progress:** notification capture, app allowlisting, sensitive-category opt-out, and SQLCipher history persistence are implemented but Android-build and instrumentation validation remain pending.
- **Backend drafted:** Supabase relay migrations and Edge Functions cover registration and ciphertext send/fetch/ack/revoke; they are untested until deployed.
- **Not yet implemented:** complete pair-QR UI, FCM wake-up service, bidirectional synchronization UI/pipeline, and release pipeline.
- The supplied ZIP was inspected: its 23 files exactly match repository `HEAD`; it omits only `.github/workflows/autopilot.yml` and contains no additional source to integrate.

See:
- [`docs/ARCHITECTURE_AUDIT.md`](docs/ARCHITECTURE_AUDIT.md)
- [`docs/backend/PAIRING_CONTRACT.md`](docs/backend/PAIRING_CONTRACT.md)
- [`docs/IMPLEMENTATION_STATUS.md`](docs/IMPLEMENTATION_STATUS.md)
- [`docs/SECURITY.md`](docs/SECURITY.md)
- [`docs/PRIVACY.md`](docs/PRIVACY.md)
- [`docs/PAIRING.md`](docs/PAIRING.md)
- [`docs/BACKEND_SETUP.md`](docs/BACKEND_SETUP.md)
- [`docs/FIREBASE_SETUP.md`](docs/FIREBASE_SETUP.md)
- [`docs/SUPABASE_SETUP.md`](docs/SUPABASE_SETUP.md)
- [`docs/BUILD_AND_RELEASE.md`](docs/BUILD_AND_RELEASE.md)
- [`docs/TESTING.md`](docs/TESTING.md)
- [`docs/TROUBLESHOOTING.md`](docs/TROUBLESHOOTING.md)

## Requirements

- Android API 26+; compile/target SDK 35
- Java 17 toolchain for Android Gradle builds
- Gradle wrapper (not yet included)
- Supabase and Firebase projects only when their respective backend phases are ready

## Configuration

Copy `secrets.properties.example` to `secrets.properties` and fill in the public Supabase URL and anon key when the backend phase is ready. Never commit `secrets.properties`, `google-services.json`, service-role keys, device credentials, or private key material.

## Security status

No end-to-end encryption, pairing implementation, notification listener, local history, or relay transport has been completed. The SQL migration is a draft and has not been applied or integration-tested. This build does not request notification access.
