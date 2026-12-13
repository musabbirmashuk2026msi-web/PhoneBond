# PhoneBond privacy

PhoneBond captures notifications only through Android's explicit NotificationListenerService grant. It does not request SMS, receive-SMS or accessibility permissions.

The app uses an explicit app allowlist. OTP and banking notifications are excluded by default. Users can revoke Android notification access at any time.

History is stored in a SQLCipher-encrypted Room database. Device keysets and the database passphrase are intended to be wrapped with Android Keystore. The backend relay stores only short-lived ciphertext and metadata required for routing and acknowledgement.

Remote notifications are not stored in plaintext by Supabase. FCM wake-up payloads must contain no notification content.
