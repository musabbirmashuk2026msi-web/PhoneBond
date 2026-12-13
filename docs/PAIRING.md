# Pairing

## Protocol

1. The initiator creates a UUID session and 32 random bytes encoded as a URL-safe token.
2. The initiator hashes the token with SHA-256 for the backend and sends only public keysets in the QR offer.
3. The responder scans and validates the version, expiry and UUIDs.
4. The backend atomically claims the token under the database row lock.
5. Both devices derive and compare a safety fingerprint from both public identities and the pairing ID.
6. Both parties confirm locally.
7. Revocation removes the pair and prevents relay send.

The raw QR token is never stored in Supabase or logs. QR payloads expire after ten minutes. Concurrent claims must have exactly one winner.
