# Ping 2.2 — release readiness and feature boundary

## Existing features retained in this source snapshot

- Supabase email/password authentication, profiles and username lookup.
- Direct/group conversations and text/image/file/audio/video messages.
- Realtime updates, typing/read/unread markers and REST reconciliation.
- Replies, forwarding, edits, soft deletion, pinning, reactions, saved messages and search.
- Voice-note recording and private attachments.
- 24-hour text/photo statuses and cleanup Edge Function source.
- Encrypted local outbox for text/media/edits/reactions with WorkManager retries.
- Group member/admin/owner operations, abuse-report RPC, JSON export and account deletion support.
- Android Keystore session storage, private Supabase Storage and optional FCM integration.

## Added in Ping 2.2 source

- One-to-one voice calls.
- Group voice calls.
- One-to-one video calls.
- Group video calls with multiple video-track rendering.
- Authenticated call invitation/accept/decline/leave RPCs with participant-scoped RLS.
- LiveKit token Edge Function that checks the user's accepted participant row under RLS before signing a short-lived, room-scoped credential.
- Optional incoming call notification through the existing FCM webhook path.

These are integrated source paths, not yet validated live features. See `docs/CALLS_AND_DEPLOYMENT.md` for required project setup and current call limitations.

## Requires owner configuration / deployment

- Apply `202612030003_ping_calls.sql` after the existing core, feature and group/account migrations.
- Create a LiveKit Cloud project and set `LIVEKIT_URL`, `LIVEKIT_API_KEY`, and `LIVEKIT_API_SECRET` as Supabase Edge Function secrets.
- Deploy `ping-call-token`. It uses Supabase JWT verification and must never expose the LiveKit API secret.
- For FCM, configure Firebase, deploy `ping-push`, set its service-account/webhook secrets, and create both messages INSERT and ping_calls INSERT webhooks.
- Existing account deletion and status cleanup Edge Functions still require deployment; status cleanup still requires its Cron/Vault schedule.
- Add existing Supabase URL and publishable key as the current GitHub Actions secrets to build the APK.

## Not implemented / not claimed

- Signal Protocol E2EE, identity keys, signed/one-time prekeys, Double Ratchet sessions, key verification, encrypted media/reactions and secure multi-device recovery.
- Background/locked-screen calling foreground service, stale-call/participant heartbeat cleanup, and automatic renewal of the 20-minute LiveKit participant token.
- Dedicated moderation console, legal/privacy review and independent anti-abuse operations.
- Independent penetration test, cryptographic review, accessibility/performance test or production SLA.

The official Signal `libsignal` codebase is AGPL-3.0 and states that external use outside Signal is unsupported. A deliberate licensing and native toolchain decision is required before integration. A homemade encryption feature must not be presented as Signal Protocol E2EE.

## Verification gates

A successful static check proves only that expected files and code patterns are present. A successful Gradle task proves compilation/unit tests only. Neither proves deployed SQL correctness, notification delivery, audio/video reliability, security isolation or E2EE.

Before a release candidate:

1. Run `python scripts/verify_project.py`.
2. Run `gradle --no-daemon clean testDebugUnitTest assembleDebug` using JDK 17 and Android SDK 36.
3. Apply all required migrations to staging and test database permissions with at least two independent accounts.
4. Test direct voice/video and group voice/video calls on physical devices and separate networks.
5. Test denied permissions, decline/leave behavior, network switching, token expiry and call end cleanup.
6. Test offline text/media/edit/reaction retries after process death and device restart.
7. Test group role boundaries, report rate limits, JSON export, account deletion, FCM and scheduled status cleanup.
8. Test on phones and tablets; inspect battery use, accessibility, performance and logs.
9. Do not describe Ping as Signal E2EE or production-ready until the relevant implementation is completed and independently validated.
