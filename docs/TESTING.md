# Testing

Current executable local gate: core JUnit tests compiled and run with JDK 17/Kotlin 2.0.21.

Completed executed gate: 16 core tests covering OTP, notification filtering/deduplication, Tink encryption/signature behavior, replay/expiry, stable identity fingerprints and pairing lifecycle.

The Android Gradle build, SQLCipher instrumentation, Supabase migrations, Edge Functions and two-physical-device flows are not passed until executed in a configured environment.
