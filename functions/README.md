# Family Firebase Functions

These functions deliver data-only FCM notifications for incoming calls, call-state changes, and new direct messages.

## Deploy

1. Install Firebase CLI and authenticate with an account that has access to the Family Firebase project.
2. Confirm the Firebase project selected by `firebase use` is the same project used by `app/google-services.json`.
3. Deploy functions: `firebase deploy --only functions`.
4. Deploy Firestore rules separately after reviewing them: `firebase deploy --only firestore:rules`.

Cloud Functions deployment requires a Firebase project with billing enabled (Blaze plan). No service-account key or FCM server key is stored in this repository; the Admin SDK uses the managed runtime identity.

## TURN is still required for reliable peer-to-peer calls

The Android app must obtain short-lived TURN credentials from a trusted backend. Never commit TURN usernames/passwords or embed permanent provider credentials in the APK. Configure a TURN provider or a coturn server, then expose a callable HTTPS endpoint that authenticates the Firebase user and returns short-lived ICE credentials. STUN-only connections are best-effort and cannot guarantee connectivity across carrier-grade NATs and restrictive networks.

## Important

These functions provide push delivery only. They do not implement WebRTC media transport. The Android client still needs a complete offer/answer/ICE implementation and two-device audio/video acceptance testing before a release can be described as supporting real calls.
