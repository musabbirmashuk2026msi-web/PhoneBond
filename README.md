# PhoneBond

**Two Phones. One Connected Experience.**

PhoneBond is an Android-to-Android notification synchronization app in early development. The Android application includes a Compose dashboard, backend registration, notification capture, QR pairing, and encrypted relay code. Backend deployment and physical-device verification are still required; this is not production-ready.

## Current implementation status

This is an in-progress engineering workspace, not a complete app and not production-ready.

- **Implemented in source:** Android/Compose dashboard, device registration, notification capture and filtering, SQLCipher-backed local history, QR pairing, and encrypted relay code.
- **Supabase backend:** Three migrations and eleven Edge Functions are checked in, but have not been verified against a deployed project.
- **Build configuration:** Debug builds require an HTTPS Supabase project URL and public anon key. GitHub Actions reads repository secrets named `SUPABASE_URL` and `SUPABASE_ANON_KEY`, validates them, and embeds them in the debug APK. The anon key is public client configuration, not a server secret.
- **Not production-ready:** Backend deployment and integration, Firebase setup, physical-device validation, and release signing remain outstanding.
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
- Gradle wrapper
- Supabase and Firebase projects only when their respective backend phases are ready

## Configuration

For local builds, copy `secrets.properties.example` to the ignored root-level `secrets.properties` and set `SUPABASE_URL` to `https://<20-character-project-ref>.supabase.co` and `SUPABASE_ANON_KEY` to the project's public anon key. Builds fail if either value is missing or invalid. CI reads those values from repository Actions secrets and does not upload the properties file. Never put `SUPABASE_SERVICE_ROLE_KEY` in Android configuration or commit `secrets.properties`, `google-services.json`, device credentials, or private key material. See [`docs/SUPABASE_SETUP.md`](docs/SUPABASE_SETUP.md) for backend deployment steps.

## Security status

The Android APK necessarily contains the public anon key; it must never contain a service-role key. Registration requires the deployed `register-device` function and database migrations. The current backend source has not been deployed or integration-tested, and release signing is not configured.
