# Ping 2.0 database model

## Existing core tables

- `profiles`: display name, username, about text and optional avatar path. Client profile reads are restricted; a narrow RPC handles user lookup.
- `conversations`: direct/group conversation metadata.
- `conversation_members`: membership, role, join date and current user's read marker.
- `messages`: text/media metadata, sender, nonce, timestamps, soft-delete marker, reply/forward references, edit timestamp, pin metadata and attachment metadata.
- `typing_presence`: short-lived typing state.
- `user_blocks`: block relationships.
- Storage bucket `ping-media`: private media in `{conversation_uuid}/{random_filename}` and status media in `status/{user_uuid}/{random_filename}`.

## Ping 2.0 tables

- `message_reactions`: `(message_id, user_id, emoji)` primary key; RLS checks chat membership and own-user writes.
- `message_stars`: one saved-message row per `(message_id, user_id)`; only the owner sees/removes their saved rows.
- `ping_statuses`: text or photo update with `created_at` and `expires_at`; visible to the owner and users sharing a conversation, with block checks.
- `ping_push_tokens`: per-account Android FCM tokens; users may manage only their own tokens.

## Important functions and constraints

- `ping_send_text`: authorized, idempotent text insert using `(sender_id, client_nonce)`; validates membership, blocks, replies and forwarded source visibility.
- `ping_toggle_pin`: validates that the caller belongs to the message's conversation.
- `ping_search_messages`: searches only the caller's conversations.
- `ping_list_statuses` / `ping_can_view_status`: return only unexpired, contact-visible statuses while keeping membership enumeration private.
- `ping_validate_message_links`: rejects replies to a different conversation.
- `ping_mark_message_edited`: sets edit timestamp when body changes.

Run migrations as the Supabase project owner, never from the mobile client. Keep the bucket private. Never disable RLS to make a screen work.
