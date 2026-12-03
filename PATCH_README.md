# Ping 1.2.0 — complete source package

This folder is a complete project snapshot for `VoidPhantoms/Ping`, not a small overlay patch. It merges the original source, the REA reliability patch, the latest Android build settings, and the ForgeHouse-inspired native UI redesign.

## Included

- Full Kotlin / Jetpack Compose app source and existing Supabase migration.
- Violet Liquid Glass design system: black background, violet liquid ambience, translucent glass components, pill controls, and updated chat bubbles.
- Supabase Realtime URL repair and auth-confirmation deep-link handling.
- Regression unit tests for Realtime URL creation and the auth callback parser.
- Android build workflow and separate optional REA/JADX APK-analysis workflow.
- Engineering audit, design notes and QA checklist.

## Important visual boundary

Only the visual language from the user's own ForgeHouse website is adapted. Ping is not a gym app: no ForgeHouse logo, gym copy, trainers, classes, pricing, photographs or fitness sections are included. The original Ping logo is kept unchanged. The desktop WebGL liquid shader is approximated with a low-detail native Compose Canvas background, rather than embedding the website's JavaScript in Android.

## Supabase setting

In the Ping Supabase project, add this exact value under **Authentication → URL Configuration → Redirect URLs**:

```text
com.voidphantoms.ping://auth-callback
```

The app sends it as the sign-up redirect target. Generate a new confirmation email after adding it; old links that already point to `localhost:3000` retain the old redirect.

Use only the Supabase root Project URL and its publishable key as the repository Actions secrets:

- `PING_SUPABASE_URL`
- `PING_SUPABASE_PUBLISHABLE_KEY`

Never place the service-role/secret key or database password in the Android app or GitHub source.

## Build

The included `.github/workflows/android.yml` builds the debug APK with Java 17, Android API 36 and Gradle 8.13. The included `scripts/verify_project.py` performs source/static integrity checks. GitHub Actions must run `testDebugUnitTest` and `assembleDebug` on this 1.2.0 revision before installation.

After a successful build on `main`, `.github/workflows/ping-rea-analysis.yml` performs a separate static APK review using the pinned REA/JADX toolchain and uploads Evidence as `ping-rea-static-analysis`.

## Validation status

- 80/80 source/static checks pass in this package.
- XML manifest parsing and workflow YAML parsing pass.
- The pure-JVM auth callback parser was smoke-tested during patch preparation.
- This container has no Gradle installation or Android SDK/ADB. Therefore this exact 1.2.0 snapshot has **not** been built into an APK here and has **not** been tested on the Samsung device or in a two-device messaging session.
- The private GitHub repo could not be read through the connected GitHub tool (404), so no commit was pushed. Apply this project snapshot to your private repository, run Actions, and install the newly built APK.

## Release limitations

This is still a beta messaging app, not a WhatsApp/Telegram replacement. End-to-end encryption, background push notifications, durable offline outbox, calls, voice notes, multi-device cryptographic keys, account export/deletion and release signing are not implemented or validated. TLS and Supabase RLS do not equal end-to-end encryption.
