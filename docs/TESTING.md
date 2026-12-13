# Testing

Current executable local gate: core JUnit tests compiled and run with JDK 17/Kotlin 2.0.21.

Completed executed gate: 16 core tests covering OTP, notification filtering/deduplication, Tink encryption/signature behavior, replay/expiry, stable identity fingerprints and pairing lifecycle.

The Android Gradle build, SQLCipher instrumentation, Supabase migrations, Edge Functions and two-physical-device flows are not passed until executed in a configured environment.

The Android Actions workflow now has `workflow_dispatch`, runs unit tests plus debug APK/release AAB tasks, and uploads outputs as a build artifact. The last observed repository runs were `action_required` with zero jobs; no artifacts are available until repository Actions approval/policy is resolved and a run succeeds.
