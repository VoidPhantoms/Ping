# Ping 2.1 — upgrade package for the existing Ping app

This is an in-place upgrade of the existing `VoidPhantoms/Ping` Android application. It is not a new or replacement app.

## Preserved identity

- Android application ID: `com.voidphantoms.ping`
- Existing Ping logo and brand name
- Existing Supabase project and database foundation
- Kotlin + Jetpack Compose Android architecture

## Added in this source snapshot

- Replies, cross-chat forwarding, message editing, soft deletion and pinning.
- Emoji reactions, saved messages and message search.
- Private image, PDF, office document, audio and video attachments up to 25 MB; AAC/M4A voice-note recording.
- 24-hour text/photo status updates with shared-chat visibility.
- Encrypted offline text/media/edit/reaction outbox with WorkManager retry and stable media retry IDs.
- Group member list, rename, add/remove, admin promotion/demotion, ownership transfer and leave-group action.
- Rate-limited abuse reports, reporter-private report access and report-sender action in group chats.
- JSON account export and server-side account deletion with recent-sign-in and email confirmation.
- Status cleanup Edge Function and a documented Supabase Cron/Vault schedule.
- Optional Firebase Cloud Messaging client and Supabase Edge Function sender.

## Apply the migrations to the existing Supabase project

Do not reset or drop existing tables. On the existing Ping project where the core and 2.0 migrations have already been applied, run only:

`supabase/migrations/202612030002_ping_account_groups.sql`

Deploy `supabase/functions/ping-delete-account` and `supabase/functions/ping-cleanup-status`. Install the documented `pg_cron`/`pg_net`/Vault schedule to enable physical deletion of expired status media. Until deployment/scheduling is performed, the source code alone does not activate those server features.

## Validation

`python scripts/verify_project.py` performs source/static integrity checks. A Kotlin compiler syntax pass reported no parser diagnostics, but the compiler lacked Android/Compose dependencies. This environment has no Gradle installation, Android SDK, ADB, PostgreSQL or connected Supabase project. Thus no APK build, Android unit-test run, SQL execution, Edge Function deployment or live backend test is claimed.

## Not included / not claimed

- Signal Protocol end-to-end encryption and multi-device cryptographic identity/key lifecycle.
- Voice/video calling and call signaling/relay infrastructure.
- A dedicated moderation console, independent security audit, privacy/legal review or production SLA.

These must not be represented as implemented. See `docs/RELEASE_READINESS.md` and `docs/SECURITY_AND_LIMITS.md` for feature boundaries.


## Ping 2.2 cloud calling addition

This delivery adds the LiveKit-backed one-to-one/group voice/video source path, Supabase call-state migration, authenticated token function, optional call push, and deployment checklist. Signal Protocol E2EE and background/locked-screen calling remain unimplemented and are explicitly disclosed in `docs/FINAL_HANDOFF.md`.
