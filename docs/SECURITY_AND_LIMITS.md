# Ping 2.1 — security and privacy boundaries

## Implemented protections

- The Android app uses only the Supabase publishable/anon key. It never contains a service-role key or database password.
- Product tables use Row Level Security; conversation access is based on membership.
- Direct/group conversation creation and higher-risk message and group-management operations use restricted Postgres RPCs.
- Group role changes are server-validated; only the owner can promote/demote admins or transfer ownership. Admins can manage regular members.
- Replies are constrained to the same conversation. Forwarding checks that the sender can access the source message.
- Message edits are limited to the sender and a non-deleted row. Soft deletion remains author-scoped.
- Reactions and saved messages are scoped to the authenticated user and valid chat membership.
- Reports are created through a rate-limited RPC; client-side direct inserts and moderation-status updates are revoked. Reporters can read only their own reports.
- Search and JSON export return only content from conversations the caller belongs to.
- Media objects live in a private bucket, with conversation membership/status visibility policies, an allowlisted MIME set and a 25 MB cap.
- Access/refresh tokens and pending outbox text, media bytes, edits and reaction intentions use AES-GCM keys protected by Android Keystore.
- WorkManager retry uses stable idempotency IDs and deterministic media paths to avoid duplicate uploads/messages after a lost response.
- Account deletion is handled in a server-only Edge Function, requires a recent sign-in and typed email confirmation, removes storage objects owned by the account, then deletes the Auth user. It is destructive and cannot be undone.
- Expired status media cleanup is implemented as a server Edge Function and becomes automatic only after the documented Cron/Vault schedule is installed.
- Push credentials are server-side Edge Function secrets only; lock-screen notification copy is generic.
- Network transport to Supabase uses HTTPS/WSS.

## Important limitations

1. **No end-to-end encryption.** TLS protects network transport, but message bodies are stored as readable text in Supabase Postgres. The database/project operator can access them. Do not market Ping as Signal-secure or E2EE.
2. **No calls.** Voice/video calls and TURN/SFU infrastructure are not included. A STUN-only design cannot guarantee connectivity across restrictive NATs/mobile networks; TURN relay requires an always-on server.
3. **Offline work is device-local.** Pending text, attachments, edits and reaction intentions are encrypted locally and retried by WorkManager. This queue is not cloud backup. Status publishing and other account-level actions are not queued offline.
4. **Push is optional and requires setup.** FCM delivery is best-effort. A database webhook, deployed Edge Function, Firebase Android configuration, service-account secrets and Android notification permission are required.
5. **Status object cleanup requires deployment.** Expired statuses are hidden at 24 hours. Physical media/row deletion runs every 15 minutes only after `ping-cleanup-status` is deployed and the Cron/Vault schedule is installed.
6. **Moderation operations are not a console.** User reporting works, but staff must review the private report table through protected Supabase Dashboard/server tooling. A full response workflow, privacy policy and retention rules remain necessary before public distribution.
7. **No independent security audit or penetration test.** Source-level RLS and static checks do not certify the service as secure.

## Credentials

Never commit any of these:

- Supabase service-role/secret key or database password.
- Firebase service-account private key.
- FCM webhook shared secret or status-cleanup secret.
- Android release signing key or passwords.

The Supabase publishable key is a client-side identifier, not an authorization substitute. RLS and server-side checks must protect all user data.

## Free service limits

FCM is listed as no-cost by Firebase. Supabase Free has finite storage, database, egress and function-invocation quotas, and may pause projects after one week of low activity. It is suitable for a small beta, not a promise of zero-cost unlimited public operation. Calls are not included in this source snapshot; a hosted TURN relay may create ongoing infrastructure costs.

## Required before public release

- Threat model and independent E2EE/security review if private messaging is advertised.
- Automated database authorization tests and two-device integration tests.
- Moderation response workflow, retention policy and privacy policy.
- Backup/restore plan and monitoring; the Supabase Free plan does not provide production SLA or automatic database backups.
- Release signing, dependency review, Play distribution review and accessibility/performance testing.
