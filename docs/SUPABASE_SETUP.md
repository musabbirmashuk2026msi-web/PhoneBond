# Supabase setup

1. Create a Supabase project.
2. Apply migrations in lexical order under `supabase/migrations`.
3. Deploy each function in `supabase/functions` using the Supabase CLI.
4. `supabase/config.toml` disables Supabase JWT verification; the functions enforce `x-phonebond-device-token` authentication themselves. Do not remove that application-level check.
5. Copy `secrets.properties.example` to `secrets.properties` and set the project URL and public anon key.

Set these Edge Function secrets:

- `SUPABASE_SERVICE_ROLE_KEY`
- `SUPABASE_URL`

Never expose service-role access to Android or logs.
