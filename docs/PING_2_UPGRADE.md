# Ping 2.1 — upgrade implementation and rollout

This is an in-place upgrade of the existing Ping Android project. It preserves `com.voidphantoms.ping`, the existing Ping logo, the Supabase REST/Auth/Realtime architecture and the current database. It does not create a second application.

## Feature implementation map

| Feature | Implementation |
|---|---|
| Replies | `messages.reply_to_id`; same-conversation validation trigger; reply preview in the bubble |
| Forwarding | Cross-chat destination picker; `messages.forwarded_from_id`; source visibility validated by the database |
| Editing / deletion | Author-only edit; existing author-only soft-delete retained |
| Pinning | `ping_toggle_pin` security-definer RPC validates active conversation membership |
| Reactions / saved messages | RLS tables, supported emoji validation, counts and per-user saved-message list |
| Message search | `ping_search_messages` searches only conversations where the caller is a member |
| File transfer | Private `ping-media` bucket; 25 MB maximum; MIME allowlist; signed downloads |
| Voice notes | Android `MediaRecorder`, AAC/MP4 voice note upload |
| Status updates | Text/photo updates, mutual-conversation visibility, 24-hour expiry filtering |
| Offline queue | SQLite outbox with AES-GCM/Android Keystore protection for text, media bytes, edits and reaction intentions |
| Retry de-duplication | Stable text/media UUID nonce and deterministic media object path |
| Group management | Server-checked owner/admin/member roles, rename, add/remove, promote/demote, ownership transfer and leave |
| Abuse reports | `ping_report_user()` validates target/context and throttles repeated reports; clients cannot insert directly or edit moderation status |
| Account export | `ping_export_my_data()` returns caller-scoped JSON; Android document picker saves it locally |
| Account deletion | Server-only Edge Function checks recent sign-in and typed email, removes owned Storage objects, then deletes Auth account |
| Status media cleanup | Edge Function removes expired objects with the Storage API and deletes expired rows; Cron/Vault schedule invokes it every 15 minutes |
| Push | Optional FCM Android client plus Supabase Edge Function sender |

## Offline behavior

The local outbox is encrypted with AES-GCM and an Android Keystore key. WorkManager retries when Android reports a connected network. The worker preserves a stable client nonce for media uploads and sends idempotent desired-state reaction operations. Queued records are local to one installation, not a cloud backup. If a user signs out, that user's queued records are cleared.

## Database migration — do not reset the project

For the existing deployment that already has the Ping core and Ping 2.0 migration, run only:

`supabase/migrations/202612030002_ping_account_groups.sql`

For a fresh Ping database, apply these in order:

1. `202612020001_ping_core.sql`
2. `202612030001_ping_2_features.sql`
3. `202612030002_ping_account_groups.sql`

The new migration uses additive/alter operations and preserves existing messages and profiles. Review and test it on a staging project before production. If the SQL editor reports an error, stop and inspect the exact error; do not reset the database.

## Account deletion and status cleanup deployment

Deploy from the project root using Supabase CLI:

```bash
supabase functions deploy ping-delete-account
supabase functions deploy ping-cleanup-status
supabase secrets set PING_STATUS_CLEANUP_SECRET="<new-random-secret-at-least-32-characters>"
```

Use the steps in `docs/PING_2_1_GROUPS_REPORTS_ACCOUNT.md` to store the project URL, publishable key and cleanup secret in Vault and schedule `ping-cleanup-status` via `pg_cron`/`pg_net`. Do not place a service-role key or cleanup secret in Android or GitHub app-build configuration.

## Deferred advanced capabilities

### Signal Protocol end-to-end encryption

Not implemented. TLS protects transport, but message bodies remain readable to the Supabase database/project operator. A production Signal Protocol implementation requires device identity, signed/one-time prekeys, session establishment and ratcheting, key-change handling, secure key verification/recovery, group sender-key lifecycle, encrypted attachments, migration semantics and independent protocol review. Do not wrap plaintext in a home-grown cipher and call it E2EE.

### Voice/video calls

Not implemented. A complete calling feature requires WebRTC signaling, audio/video lifecycle/UI, permissions, network switching, audio routing, ICE handling, and relay infrastructure for networks where direct peer connectivity fails. A STUN-only implementation cannot guarantee successful mobile-carrier/NAT traversal; a dependable TURN relay needs an always-on host.

## Validation

- [ ] Run `python scripts/verify_project.py`.
- [ ] Run `gradle --no-daemon clean testDebugUnitTest assembleDebug` using JDK 17 and Android SDK 36.
- [ ] Apply the new migration on a staging Supabase project; verify RLS and PostgREST.
- [ ] Test group roles, report throttling/context, export and account deletion with disposable accounts.
- [ ] Test media/edit/reaction offline queues after force-stop, restart and reconnect.
- [ ] Test status cleanup after deploying the Edge Function and Cron schedule.
- [ ] Test on at least two real Android devices; inspect Logcat and backend logs before public release.
