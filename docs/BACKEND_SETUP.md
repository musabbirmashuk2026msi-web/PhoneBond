# Backend setup

1. Create a Supabase project.
2. Apply `supabase/migrations/202612140001_pairing_sessions.sql`.
3. Apply `supabase/migrations/202612140002_phonebond_secure_relay.sql`.
4. Deploy every folder in `supabase/functions` with the Supabase CLI.
5. Set `SUPABASE_URL` and `SUPABASE_ANON_KEY` only in `secrets.properties`.
6. Set `SUPABASE_SERVICE_ROLE_KEY` only as an Edge Function secret.
7. Schedule `cleanup-expired` after deployment.
8. Configure RLS and verify direct `anon`/`authenticated` table access is denied.

Do not set the service-role key in Android BuildConfig, GitHub secrets used for client builds, or source files.
