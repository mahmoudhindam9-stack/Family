# Family ❤️

Real-time Android messenger built with Kotlin, Jetpack Compose, Firebase Authentication (Google Sign-In via Credential Manager), and Cloud Firestore.

## Core Architecture & Features

- **Automatic Google Registration**: Any user who signs in with their Google account is immediately and idempotently registered in Firestore without manual username forms, administrator approval, invitations, or account limits.
- **Global Registered Users Directory (`/public_profiles/{uid}`)**: Every authenticated user automatically appears in the real-time directory with their Google display name and profile picture while private email addresses remain isolated in `/users/{userId}`.
- **Direct 1-to-1 Real-Time Messaging (`/conversations/{conversationId}/messages/{messageId}`)**: Tap any registered user in the Chats or Users tab to immediately open or create a deterministic private conversation and exchange real-time messages across devices.
- **Zero-Trust Firestore Security Rules**: Enforces strict participant membership for private conversations and messages, prevents sender identity spoofing, and isolates private user account data.

## Android Configuration
- Application ID: `com.family.messenger`
- Kotlin + Jetpack Compose (Material 3)
- Minimum SDK: 26 | Target & Compile SDK: 35

## Build & Verify
```bash
gradle :app:compileDebugKotlin
gradle :app:testDebugUnitTest
gradle :app:assembleDebug
```