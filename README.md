# Family ❤️ — Android Messaging & HD Calling App

Application ID: `com.family.messenger`  
Repository: `https://github.com/mahmoudhindam9-stack/Family`

## Key Features
- **Automatic Google Sign-In Registration**: One-tap Google authentication via Jetpack Credential Manager automatically registers every user into `/users/{uid}` and `/public_profiles/{uid}` with offline-resilient startup and zero manual approval barriers.
- **Global User Directory & Real-Time 1-to-1 Private Messaging**: Every signed-in user appears immediately in Chats. Private conversations use deterministic `/conversations/{uidA}__{uidB}/messages/{messageId}` threads with zero demo/fake data.
- **Chat Media & Voice Notes**: Supports zero-permission Android Photo Picker images/videos, direct camera photo/video capture via `FileProvider`, file attachments, and `.m4a` voice-note recording/playback backed by Firebase Storage.
- **Profile Personalization & Data Protection**: Upload, change, or remove profile photos; customize message notification sounds and call ringtones; and create manual full cloud backups (`/user_backups`) without ever auto-deleting user content.
- **Live HD WebRTC Voice & Video Calls**: Full two-way WebRTC audio/video calling via `/call_sessions/{sessionId}` and ICE signaling, front/back camera switching, earpiece proximity screen-off sensor, and immediate two-way call termination sync.
- **Background Real-Time Notifications**: Persistent real-time listener service + FCM integration for instant status-bar, lock-screen, and heads-up notifications for incoming messages and calls.
- **In-App GitHub Releases Auto-Updater**: Checks public GitHub Releases (`mahmoudhindam9-stack/Family`), downloads `family-latest.apk`, verifies SHA-256 and package signing certificate against the installed app, and launches seamless in-place upgrades.