# Supabase setup

Copy `secrets.properties.example` to `secrets.properties` and set the public project URL and anon key. Supabase anon keys are safe to include in Android code only with RLS and server-side authorization enforced.

Create Edge Function secrets:

- `SUPABASE_SERVICE_ROLE_KEY`
- `SUPABASE_URL`

Never expose service-role access to Android or logs.
