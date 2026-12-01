# Family ❤️

Private family messenger for one closed group of up to five approved members.

## Project status

Initial Android project scaffold. Messaging, media delivery, voice/video calling, account approval, and production update delivery are planned milestones and are not yet production-ready.

## Android
- Application ID: `com.family.messenger`
- Version: `1.0.0` (versionCode 1)
- Kotlin + Jetpack Compose

## Build
Open in Android Studio with JDK 17 and Android SDK 35, then build the `app` configuration.

## Releases and updates
Signed APKs will be distributed through GitHub Releases. Standard Android sideload updates require user confirmation and the same signing certificate as the installed app.

Never commit signing keys, passwords, or backend service-role secrets. Enforce the five-member family limit server-side.