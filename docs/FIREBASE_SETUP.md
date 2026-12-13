# Firebase setup

1. Create a Firebase project and Android app with application ID `com.phonebond`.
2. Download `google-services.json`.
3. Put it in `app/google-services.json`; the file is ignored by Git.
4. Enable Firebase Cloud Messaging.
5. Store FCM tokens privately on the device and send only a hash to the backend.
6. Configure the backend sender to emit data-only messages containing `channel=phonebond-sync-wakeup`.
7. Never include notification text, OTP codes or encryption keys in FCM payloads.
