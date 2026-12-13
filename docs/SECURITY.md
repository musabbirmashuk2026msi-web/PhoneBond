# PhoneBond security

## Implemented cryptography

- Tink 1.15.0 P-256 ECIES with HKDF-SHA256 and AES-128-GCM for notification payload confidentiality.
- Tink ECDSA P-256 for sender signatures.
- Canonical associated data binds message metadata to ciphertext.
- AES-256-GCM protects local SQLCipher passphrase data and notification/history records.
- Android Keystore wraps Tink private keysets with `AndroidKeysetManager`.
- Private key material is never included in QR payloads or backend requests.
- A 32-byte random pairing token is single-use and stored in the database only as SHA-256.

## Pending security gates

- Deploy and integration-test the Supabase schema and Edge Functions.
- Complete Android public-private identity key exchange and staged key rotation.
- Complete replay-acceptance persistence and atomic database replay checks.
- Run a dependency audit, Android instrumentation tests, two-device tests and independent cryptographic review.

## Required boundaries

- Supabase anon keys are public client configuration, never service-role keys.
- Never store plaintext notification content in Supabase.
- Never log ciphertext metadata, pairing tokens, OTP codes or credentials.
