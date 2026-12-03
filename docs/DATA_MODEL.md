# Ping database model

- `profiles`: display name, username, about text and optional avatar object path. Direct table reads are limited to the signed-in user; `ping_search_people` offers exact username lookup with a one-row limit.
- `conversations`: direct or group conversation metadata.
- `conversation_members`: membership, owner/member role and the current user's last-read timestamp.
- `messages`: text/image message metadata, sender, per-sender client nonce, timestamps, soft-delete marker and private storage path.
- `typing_presence`: short-lived typing fallback; rows become stale after seven seconds.
- `user_blocks`: account-level block relationship.
- Storage bucket `ping-media`: private images under `{conversation_uuid}/{random_uuid}.{jpg|png|webp}`.

RLS policies are defined in `supabase/migrations/202612020001_ping_core.sql`. Run the migration as the Supabase project owner, never with a mobile client.
