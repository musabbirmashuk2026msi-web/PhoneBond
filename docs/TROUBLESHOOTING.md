# Troubleshooting

## Notification access

Open Android Settings and remove/re-add PhoneBond notification access if notifications stop. OEM battery settings may terminate background services.

## No synchronization

Verify network connectivity, WorkManager status, Firebase data wake-ups, notification access, app allowlist, pairing status and Supabase/Firebase configuration.

## Offline queue

The local queue retries with backoff. It cannot guarantee delivery under Force Stop, Doze, OEM restrictions or unavailable Google Play Services.

## Revoked or expired pairing

Unpair and create a fresh QR session. Pairing sessions expire after ten minutes.
