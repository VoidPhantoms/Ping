# Ping 2.1 — groups, reports, exports, account deletion, status expiry

This package extends the existing Ping app and Supabase project. It does not replace the app, package ID, logo, project URL, or database.

## Database migration

Apply these migrations in order in Supabase SQL Editor. Do not reset the project:

1. `202612020001_ping_core.sql` — only for a new empty Ping database; do not rerun on an existing live project.
2. `202612030001_ping_2_features.sql` — only if this has not already been applied.
3. `202612030002_ping_account_groups.sql` — apply once; it is safe to rerun.

The final migration adds owner/admin/member group roles, server-checked group administration RPCs, private user reports, a caller-scoped JSON data export, and the service-role-only media inventory RPC used by account deletion.

## Deploy account deletion

Deploy from the repository root with the Supabase CLI connected to the existing project:

```sh
supabase functions deploy ping-delete-account
```

The function requires the standard Supabase server environment (`SUPABASE_URL`, `SUPABASE_ANON_KEY` and `SUPABASE_SERVICE_ROLE_KEY`) and keeps the service-role key on the server. Never add that key to Android `BuildConfig`, GitHub Actions app secrets, or the APK. Account deletion requires a sign-in within the preceding 15 minutes and asks the user to type their own account email. It enumerates and removes all Storage objects owned by the account, then deletes the Auth user. Auth deletion cascades through profiles and memberships; messages authored by the deleted account are removed, while group conversations are retained and their creator reference becomes null.

## Schedule automatic status media expiry

Deploy the cleanup function:

```sh
supabase functions deploy ping-cleanup-status
supabase secrets set PING_STATUS_CLEANUP_SECRET="<a-new-random-secret-at-least-32-characters>"
```

In Supabase Dashboard, enable the `pg_cron`, `pg_net`, and Vault extensions. Store the project URL, publishable key, and the same cleanup secret in Vault; do not paste secrets into a committed migration or APK. Then run the following SQL after replacing the placeholders with Vault secret names you created:

```sql
select cron.schedule(
  'ping-expired-status-media-cleanup',
  '*/15 * * * *',
  $$
  select net.http_post(
    url := (select decrypted_secret from vault.decrypted_secrets where name='ping_project_url') || '/functions/v1/ping-cleanup-status',
    headers := jsonb_build_object(
      'Content-Type', 'application/json',
      'apikey', (select decrypted_secret from vault.decrypted_secrets where name='ping_publishable_key'),
      'Authorization', 'Bearer ' || (select decrypted_secret from vault.decrypted_secrets where name='ping_cleanup_secret')
    ),
    body := '{}'::jsonb
  );
  $$
);
```

The cleanup function deletes expired status media from the private `ping-media` bucket first, then deletes the matching expired status rows. It runs every 15 minutes after this schedule is installed. Until deployment and scheduling are completed, status content is hidden by the database expiry filter but its Storage object may remain.

## Offline queue behavior

Pending text, media bytes, edits, and desired reaction states are encrypted with AES-GCM using an Android Keystore key before being stored in app-private SQLite. WorkManager retries them when a validated network is available. Media retries use a stable client nonce and deterministic storage path so a retry after a lost response does not create a second message. Pending rows are scoped to the signed-in account and cleared on sign-out/account deletion.

The offline media queue stores up to the app's 25 MB per-attachment limit in the local SQLite database. Users should keep adequate device storage available. This queue is local to one installation; it is not cloud backup.

## Reports

Reports are written through the rate-limited `ping_report_user()` RPC to `public.ping_user_reports`. Authenticated clients can read only their own reports; direct table inserts and client-side moderation updates are revoked, so clients cannot bypass the RPC rate limit or change moderation status. Moderators must review the table through the protected Supabase Dashboard/server tooling; there is no public moderation API or moderation console in the Android app.

## Account export

The Profile > Your Data > Export my data action requests `ping_export_my_data()` and saves a JSON file using Android's system document picker. It includes the caller's profile, memberships, messages from conversations they belong to, statuses, blocks, saved-message references, and reactions. It never exports passwords, access tokens, refresh tokens, or service-role credentials.

## Remaining release work

A successful Android build, migration run on the live project, account-deletion test account, storage owner test, and two-device offline/reconnect test are still required before calling this production-ready. Signal Protocol E2EE and WebRTC calling are tracked separately; this document does not claim either feature is implemented.
