# Ping 2.2 — QA checklist

## Build and static validation

- [ ] Run `python scripts/verify_project.py`.
- [ ] Run `gradle --no-daemon clean testDebugUnitTest assembleDebug` using JDK 17 and Android SDK 36.
- [ ] Confirm GitHub Actions uploads `ping-android-debug` for the exact revision.
- [ ] Confirm the release/debug package identity and launcher logo remain Ping.

## Supabase staging

- [ ] Confirm migrations `202612020001`, `202612030001`, and `202612030002` are installed; apply `202612030003_ping_calls.sql` to staging without resetting its database.
- [ ] Verify SQL migration completes and PostgREST reloads its schema cache.
- [ ] Confirm RLS prevents a non-member from reading messages/reactions/saved records or downloading private media.
- [ ] Confirm only shared-conversation contacts can view a live status or its image, and blocked pairs cannot see each other's statuses.
- [ ] Test reply references cannot point into a different conversation.
- [ ] Test forwarding can only reference a source message the sender can access.
- [ ] Test edit/delete ownership, pin permissions, reaction ownership and saved-message isolation.
- [ ] Test message search across the caller's conversations only.
- [ ] Test storage rejects disallowed MIME types and objects larger than 25 MB.
- [ ] Test status list hides rows after the 24-hour expiry.

## Two-account / two-device behavior

- [ ] Create two test accounts, verify confirmation deep link and password sign-in.
- [ ] Send text in both directions; verify Realtime events and REST reconciliation do not duplicate messages.
- [ ] Test reply, cross-chat forward, edit, delete, pin, unpin, save, unsave and each supported reaction.
- [ ] Send image, PDF, office document, audio and video attachments; open each on the receiving device.
- [ ] Record and send a voice note; confirm it plays through the receiving device's supported media app.
- [ ] Test text/photo status publishing, contact visibility, delete and 24-hour expiry behavior.
- [ ] Queue normal and reply messages in airplane mode, force-stop/reopen, reconnect, and confirm each reaches the server once.
- [ ] Confirm signing out removes the signed-in user's local outbox entries and push tokens.
- [ ] Test typing, read/unread markers, blocking and group conversations.
- [ ] Test group rename, add/remove, member leave, owner transfer and owner-only admin promotion/demotion; verify a non-member cannot remove or change any member.
- [ ] Test report reason validation, report-rate limit, group message-sender reporting and that one user cannot read another user's reports.
- [ ] Export a test account's JSON file and check it contains no credentials or another unrelated user's private chat.
- [ ] Delete a disposable test account after a fresh sign-in; verify owned Storage objects are removed and group ownership is safely reassigned.
- [ ] Queue media, edits and reactions in airplane mode; force-stop/reopen, reconnect and verify each action is applied once. Verify the queued attachment bytes are encrypted in the local outbox.
- [ ] Deploy `ping-cleanup-status`, install the Cron/Vault schedule, publish a disposable status and confirm its media object and row are removed after expiry.
- [ ] Test network switching, app background/foreground, process death and device restart. Confirm current call media is foreground-bound and is not expected to persist after the activity is killed or the device is locked.

## Cloud voice/video calling (LiveKit)

- [ ] Set `LIVEKIT_URL`, `LIVEKIT_API_KEY`, and `LIVEKIT_API_SECRET` in Supabase Edge Function secrets; verify none appears in Android source or APK.
- [ ] Deploy `ping-call-token`; confirm it rejects an invalid JWT, a non-member, a participant still ringing, and an ended/missed call.
- [ ] Test one-to-one voice and video calls from a direct chat on two devices.
- [ ] Test group voice and video with at least three devices; verify a late group member can answer while the room is active.
- [ ] Test microphone/camera permission denial and retry; confirm an audio-only call does not request camera permission.
- [ ] Test answer, decline, caller hang-up, member hang-up, all members leaving, and a call expiring unanswered.
- [ ] Start two calls simultaneously in the same conversation and verify database locking allows only one.
- [ ] Test call behavior over different Wi-Fi/cellular networks and after switching networks.
- [ ] Deploy `ping-push` and configure the `public.ping_calls` INSERT webhook; verify generic lock-screen content and tap-through to the correct chat.
- [ ] Test call screen dismissal, orientation change, process death and lock-screen behavior; document any limitations.

## Optional FCM

- [ ] Add the Firebase config via GitHub secret and verify the package name matches exactly.
- [ ] Deploy the `ping-push` Edge Function and set server-side credentials plus a strong webhook secret.
- [ ] Configure the Supabase `public.messages` INSERT webhook with the matching custom header.
- [ ] Test foreground/background notification delivery, Android notification permission, signed-out state and revoked tokens.
- [ ] Confirm notification copy never includes message contents.

## Device quality and release gates

- [ ] Test on at least one phone and one tablet, including keyboard, Back, rotation, large text and TalkBack.
- [ ] Review battery use, memory, scroll performance, crash logs and attachment handling.
- [ ] Complete moderation response workflow, Signal Protocol E2EE or clearly disclose its absence, background calling service and cleanup, privacy policy, backup/restore, release signing and support procedures before public distribution.
- [ ] Do not describe Ping as E2EE or production-ready until an audited protocol/key lifecycle and the full release gates are complete.
