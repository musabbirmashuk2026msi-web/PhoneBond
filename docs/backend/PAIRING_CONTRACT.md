# PhoneBond pairing backend contract (Phase 2)

## Scope

This phase defines the backend boundary; it does not yet implement cryptographic key agreement or a complete deployable Supabase backend. The SQL migration supplies the atomic single-use claim primitive. The mobile app must not call this RPC directly.

## Pairing lifecycle

1. Initiator generates a high-entropy, single-use random token locally and sends only its SHA-256 hash to the create-pairing Edge Function. The raw token is represented in the QR payload and must never be logged or stored by the relay.
2. Create-pairing stores the hash, initiator device ID, initiator public key, and short expiry. The QR payload contains the opaque token and a versioned protocol identifier; it must not contain private key material.
3. Responder scans the QR, validates the protocol version and token shape, generates its own key pair, hashes the token, then asks the Edge Function to claim it.
4. The Edge Function validates the responder's device credential and invokes `claim_pairing_token` using the server-only service-role key. The database row lock plus conditional state transition ensures only one responder can claim the token.
5. Initiator polls `get-pairing-status(pairingId)` using its device credential. The response contains only the responder's public key and pairing state. Polling must be rate-limited and stop at expiry.
6. Both devices derive a shared secret using a stable, reviewed, supported cryptographic API. They display the same short authentication string (SAS); the user compares both screens and confirms locally.
7. Confirmation is accepted only from the device credential bound to that side of the pairing. The session becomes `confirmed` only after both confirmations. A mismatch or timeout cancels the session and erases temporary key material.

## Required Edge Function operations

- `create-pairing`: authenticated initiator; creates a pending session and returns QR-safe token data.
- `claim-pairing`: authenticated responder; validates request and calls the atomic SQL claim RPC.
- `get-pairing-status`: authenticated initiator; returns responder public key and state only.
- `confirm-pairing`: authenticated participant; records its own confirmation, idempotently.
- `cancel-pairing`: authenticated participant; cancels and invalidates the session.

The original nine-function plan must be updated to include `get-pairing-status` (ten functions total if all original operations remain separate). Do not silently reuse a function with ambiguous authorization semantics.

## Database and API invariants

- Token material is high entropy; database stores only a fixed-length SHA-256 digest.
- Claim is a single transaction. Never perform token lookup and consumption as separate network calls.
- Token is single-use, expires server-side, and cannot be reclaimed after cancellation or claim.
- Pairing IDs and device IDs are UUIDs; all byte payloads have explicit upper bounds.
- Public keys are not secret, but must be authenticated as part of the pairing transcript and SAS.
- Every endpoint authenticates a device credential, checks that the device is authorized for the requested side, rate-limits, and uses bounded request/response sizes.
- The service-role key exists only in Edge Function secrets. It must never appear in Android resources, BuildConfig, logs, or repository files.
- RLS is enabled and direct `anon`/`authenticated` table access is revoked. The SECURITY DEFINER RPC pins `search_path` and is executable only by `service_role`.
- Expiry cleanup is a separate scheduled operation; correctness must not depend on cleanup running on time.

## Still required before deployment

- A concrete device credential issuance, rotation, and revocation protocol.
- Stable cryptographic library/API selection and a reviewed transcript/KDF/SAS construction.
- SQL integration tests proving exactly one winner under concurrent claims, expiry rejection, cancellation rejection, and unauthorized-role denial.
- Edge Function implementation, schema validation, rate limits, and deployment secrets.
- End-to-end tests on at least two physical Android devices.
