# PhoneBond

**Two Phones. One Connected Experience.**

PhoneBond is an Android-to-Android notification synchronization app concept. Both devices will run the same APK and pair using a QR offer plus a short authentication string. Notification content is intended to be end-to-end encrypted before it reaches the relay backend; the backend should retain only short-lived ciphertext.

## Current implementation status

This is an in-progress engineering workspace, not a complete app and not production-ready.

- **Phase 1:** Android project foundation, core domain models, SafeLogger, OTP detector, and unit-test source.
- **Phase 2:** Pairing backend contract and a PostgreSQL migration draft for atomic single-use pairing-token claims.
- **Not yet implemented:** cryptographic key agreement, full pairing UI, device credential lifecycle, Supabase Edge Functions, notification listener, FCM transport, sync history, settings, or release pipeline.

See:
- [`docs/ARCHITECTURE_AUDIT.md`](docs/ARCHITECTURE_AUDIT.md)
- [`docs/backend/PAIRING_CONTRACT.md`](docs/backend/PAIRING_CONTRACT.md)
- [`docs/IMPLEMENTATION_STATUS.md`](docs/IMPLEMENTATION_STATUS.md)

## Requirements

- Android API 26+; compile/target SDK 35
- Java 17 toolchain for Android Gradle builds
- Gradle wrapper (to be generated in a compatible Android/JDK 17 environment)
- Supabase and Firebase projects only when their respective backend phases are ready

## Configuration

Copy `secrets.properties.example` to `secrets.properties` and fill in the public Supabase URL and anon key when the backend phase is ready. Never commit `secrets.properties`, `google-services.json`, service-role keys, device credentials, or private key material.

## Security status

No end-to-end encryption, pairing implementation, notification listener, or real relay transport has been completed. The SQL migration is a draft and has not been applied or integration-tested. Do not use real OTPs or sensitive notifications with this code.
