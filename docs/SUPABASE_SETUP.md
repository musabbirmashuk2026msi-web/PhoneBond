# Supabase setup

1. Create a Supabase project.
2. Apply all migrations in lexical order:
   - `supabase/migrations/202612140001_pairing_sessions.sql`
   - `supabase/migrations/202612140002_phonebond_secure_relay.sql`
   - `supabase/migrations/202612140003_pairing_fingerprint_and_rate_limits.sql`
   - `supabase/migrations/202612140004_pairing_claim_identity.sql`
3. Deploy every function directory under `supabase/functions`:
   `ack-message`, `cancel-pairing`, `claim-pairing`, `cleanup-expired`,
   `confirm-pairing`, `create-pairing`, `fetch-pending`,
   `get-pairing-status`, `register-device`, `revoke-pair`, and `send-message`.
4. Configure Edge Function secrets `SUPABASE_URL` and `SUPABASE_SERVICE_ROLE_KEY` in Supabase. The service-role key is server-only and must never be added to GitHub Android build secrets or Android app configuration.
5. In GitHub repository **Settings → Secrets and variables → Actions**, add:
   - `SUPABASE_URL`: `https://<20-character-project-ref>.supabase.co`
   - `SUPABASE_ANON_KEY`: the project's public anon key
   - `SUPABASE_ACCESS_TOKEN`: a Supabase personal access token for the CLI
   - `SUPABASE_DB_PASSWORD`: the database password for the Supabase project
6. For local builds, copy `secrets.properties.example` to the ignored root-level `secrets.properties` and set the same two Android values. `./gradlew assembleDebug` fails early if the URL is not a valid HTTPS Supabase project URL or the public anon key is missing.

## Manual deployment workflow

Run **Actions → Deploy Supabase → Run workflow** to deploy project ref `qmdbkfspeyfsxvinvgcr`. The workflow links the project, applies the migrations with `supabase db push --linked --yes` (in migration filename order), then deploys all eleven Edge Functions listed above. It uses `SUPABASE_ACCESS_TOKEN` and `SUPABASE_DB_PASSWORD` from repository Actions secrets; do not put credentials in workflow files or logs. The workflow is manual-only and does not change the app build or its Android secrets.

## Registration flow and authentication

- The Android app creates or retrieves its local device ID, public keysets, and random device credential. It sends the device ID, display name, public keysets, and optional FCM-token hash to `POST /functions/v1/register-device`.
- The request includes the public `apikey` header and `x-phonebond-device-token`. The token is validated for format and SHA-256 hashed server-side; only the hash is stored in `devices.credential_hash`.
- The function creates a user and device record on first registration. For an existing device ID it updates the record only when the stored credential hash matches and the device is not revoked. Otherwise it returns a conflict/authentication error.
- `supabase/config.toml` sets `verify_jwt = false` for these functions. This means Supabase JWT verification is disabled at the gateway; the custom device-token checks in the Edge Functions are the application-level device authentication and must remain enabled. The anon key is public project identification, not device authentication.
- The functions use `SUPABASE_SERVICE_ROLE_KEY` only within the Supabase server environment to access tables denied to `anon` and `authenticated`. Never expose this key to Android clients or logs.

The repository contains the migrations and function source but has no proof that they have been applied/deployed to a live project. A successful APK build verifies only that the configured URL and public anon key were embedded; it does not prove that registration works. Verify registration on-device only after deployment and inspect the app's safe HTTP/backend error message if the endpoint rejects the request.
