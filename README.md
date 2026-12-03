# Ping — native Android messenger upgrade

**Project:** existing VoidPhantoms Ping app  
**Android application ID:** `com.voidphantoms.ping`  
**Source revision:** 2.2.0  
**Stack:** Kotlin, Jetpack Compose, Supabase, LiveKit WebRTC, SQLite/Android Keystore, WorkManager, optional Firebase Cloud Messaging

This repository upgrades the existing Ping Android application. It does not create a replacement app, change the application ID, replace the existing Supabase project, or replace the supplied Ping logo.

## What is implemented in this source

### Accounts and conversations
- Supabase email/password sign-up and sign-in.
- Profiles, exact username discovery, direct conversations and group conversations.
- Existing private Realtime messages, typing indicators, read markers and unread counters.
- User blocking and server-side membership checks.

### Messaging
- Text sending through an idempotent Postgres RPC, preventing duplicates after retrying a request.
- Reply previews, forwarding references, editing, soft deletion and per-chat pinning.
- Emoji reactions with counts and a per-user saved-message list in the database.
- Search across messages in conversations the signed-in user belongs to.
- Private image, PDF, office-document, text, ZIP, audio and video attachments, each limited to 25 MB.
- Voice-note recording as AAC in an MP4/M4A container.

### Updates and reliability
- Text/photo status updates that are visible to people sharing a conversation and are hidden after 24 hours.
- Encrypted local outbox for text, attachments, author edits and desired reaction states using Android Keystore AES-GCM and SQLite.
- WorkManager network-constrained retries. Stable nonces and deterministic media paths make message/media retries idempotent.
- Group management: member listing, rename, add/remove, admin promotion/demotion, ownership transfer and leaving a group.
- Abuse reports through a rate-limited server RPC, private reporter visibility and moderation-only status.
- JSON account export plus server-side, recent-sign-in-confirmed account deletion and owned-media cleanup.
- Deployable status-media cleanup Edge Function, with a 15-minute Supabase Cron/Vault schedule.
- Realtime remains the primary live delivery path; REST reconciliation recovers missed updates.
- Optional push notification client and Supabase Edge Function sender using Firebase Cloud Messaging.
- LiveKit call-room integration for one-to-one and group voice/video calling, including authenticated room-token issuance, incoming-call invitation/accept/decline flow, mic/camera controls and video-track rendering.

### Privacy and security boundaries
- Existing session tokens remain encrypted using Android Keystore.
- Supabase tables/storage use Row Level Security (RLS), private object storage and scoped database functions.
- No service-role key, Firebase service-account private key or other server credential belongs in the Android app.
- Push notification content is generic and does not expose the message body on the lock screen.
- **Ping is not end-to-end encrypted.** Message bodies remain readable to the Supabase database/project operator. Transport encryption is not E2EE. The local outbox encryption protects queued local data at rest only.
- LiveKit API credentials are issued only by the authenticated Edge Function and remain server-side.
- The current call UI is foreground-bound. Persistent call audio after backgrounding/locking and robust stale-room cleanup need another implementation and physical-device validation.

## Free technology and real limits

The application code and listed libraries are free/open source or have no-cost tiers. Firebase Cloud Messaging is listed as no-cost by Firebase. Supabase Free currently has finite quotas (including 500 MB database, 1 GB file storage, 5 GB uncached plus 5 GB cached egress, and 500,000 Edge Function invocations); a free project may pause after one week of inactivity. The free plan does not provide unlimited storage/bandwidth, guaranteed uptime, or backup/PITR coverage. Free does not mean unlimited capacity or that every provider feature is free. Review the current [Supabase pricing](https://supabase.com/pricing), [Supabase Edge Function pricing](https://supabase.com/docs/guides/functions/pricing) and [Firebase pricing](https://firebase.google.com/pricing) before a public launch.

## Setup: keep your existing Supabase project

Do not reset or drop your database. On the existing Ping project, apply migrations in order and only once per migration: `202612020001_ping_core.sql`, `202612030001_ping_2_features.sql`, `202612030002_ping_account_groups.sql`, then `202612030003_ping_calls.sql`. If earlier migrations are already installed, apply only the missing later migration(s), beginning with `202612030003_ping_calls.sql` when 2.1 is already active. Never reset the database.

Configure the original Ping connection values as GitHub Actions repository secrets:

| Secret | Value |
|---|---|
| `PING_SUPABASE_URL` | Existing Supabase project URL (`https://…supabase.co`) |
| `PING_SUPABASE_PUBLISHABLE_KEY` | Existing Supabase publishable key (or legacy anon public key) |

Never add a Supabase service-role/secret key to Android, source control, build config fields, or an APK.

## Optional: enable free background push notifications

The rest of Ping works without Firebase. To activate FCM:

1. Create a Firebase project and register an Android app with the exact package `com.voidphantoms.ping`.
2. Download its `google-services.json`. Do not commit the file; it is ignored by this repository.
3. Base64-encode the complete JSON file and save it as the GitHub Actions secret `FIREBASE_GOOGLE_SERVICES_JSON_BASE64`. The workflow injects it only during the build.
4. Create a Firebase service account with permission to send FCM messages. Store its project ID, client email and private key only as Supabase Edge Function secrets. Never put these in GitHub source or Android.
5. Deploy `supabase/functions/ping-push` as the `ping-push` Edge Function.
6. Set Edge Function secrets `PING_PUSH_WEBHOOK_SECRET`, `FCM_PROJECT_ID`, `FCM_CLIENT_EMAIL`, and `FCM_PRIVATE_KEY`. Supabase supplies its project URL and service-role key to Edge Functions; do not copy either into the app.
7. In Supabase **Database → Webhooks**, create `INSERT` webhooks for both `public.messages` and `public.ping_calls` targeting the `ping-push` Edge Function. Add the custom header `x-ping-webhook-secret` with the exact same value as `PING_PUSH_WEBHOOK_SECRET`.
8. Build/install Ping. On Android 13 and later, grant notification permission when prompted.

The webhook needs a strong random secret. Rotate it in both places together if it is exposed. FCM delivery depends on device notification settings, network availability and provider limits; no push system guarantees instant delivery.

## Build the Android app

The included `.github/workflows/android.yml` uses JDK 17, Android API 36 and Gradle 8.13. Add the two Supabase secrets above, then push the source to the existing `VoidPhantoms/Ping` repository. Open **Actions → Ping Android build**. A successful run uploads `ping-android-debug` containing `app-debug.apk`.

To build locally, use Android Studio with JDK 17 and Android SDK 36. Add a root `local.properties` file with your `sdk.dir`, `PING_SUPABASE_URL` and `PING_SUPABASE_PUBLISHABLE_KEY`; do not commit that file.

## Database migrations and account tools

- `202612020001_ping_core.sql` — original Ping schema and security foundation.
- `202612030001_ping_2_features.sql` — message metadata, reactions, saved messages, pinning, search, statuses, push token registry and private media policy expansion.
- `202612030002_ping_account_groups.sql` — group roles/management, report RPC, JSON export and account-deletion support.
- `202612030003_ping_calls.sql` — call state, participant membership, RLS and call lifecycle RPCs.

Deploy `ping-delete-account`, `ping-cleanup-status`, `ping-call-token`, and (when FCM is enabled) `ping-push` from `supabase/functions/`. Calling requires a LiveKit Cloud project and the `LIVEKIT_URL`, `LIVEKIT_API_KEY`, and `LIVEKIT_API_SECRET` Edge Function secrets. See `docs/CALLS_AND_DEPLOYMENT.md`. The status cleanup only becomes automatic after installing the documented `pg_cron`/`pg_net`/Vault schedule. Apply migrations to the existing project in order; never reset it.

Read `docs/PING_2_UPGRADE.md` for implementation details and configuration. Read `docs/SECURITY_AND_LIMITS.md` and `docs/RELEASE_READINESS.md` before distributing Ping publicly.

## Not included / not claimed

- Signal Protocol end-to-end encryption, multi-device cryptographic identity, key verification and recovery.
- Background/locked-screen calling service, stale-call cleanup and long-call token renewal; the current call path is a foreground integration requiring cloud setup and physical-device testing.
- A dedicated in-app moderation console, independent anti-spam operations, privacy policy and legal review remain release requirements.
- A successful build or real-device verification cannot be inferred from source inspection. Check the current `docs/VALIDATION_STATUS.md` and the GitHub Actions result for this exact revision.
