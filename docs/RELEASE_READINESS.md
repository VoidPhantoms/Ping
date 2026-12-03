# Ping — release readiness and feature boundary

This document distinguishes code present in the current Android project from services that still need configuration or implementation. Do not describe a feature as complete merely because it appears in a screen or roadmap.

## Implemented in this source revision

- Email/password signup and signin using Supabase Auth.
- User profiles and exact username lookup through a restricted database function.
- One-to-one direct conversations and group conversations.
- Persistent text messages in Supabase Postgres.
- Private image upload and temporary signed image retrieval.
- Realtime message updates while the app is active, with REST refresh recovery.
- Typing indicators using a private realtime topic and a short-lived database fallback.
- Read markers and unread counters.
- Soft-delete of a user's own message.
- User blocking with database-side restrictions on new direct chats and message inserts.
- Encrypted local Auth session tokens using Android Keystore AES-GCM.
- Message entrance, typing-dot and send-button feedback animations.
- A restrained graphite / mineral-periwinkle / sea-glass visual system using the supplied Ping logo.

## Configuration required before a live test

1. Create a Supabase project.
2. Apply `supabase/migrations/202612020001_ping_core.sql` as the project owner.
3. Configure the email provider and confirmation behaviour.
4. Add only the project URL and publishable key as GitHub Actions secrets (or local build properties).
5. Build the APK and test with two distinct accounts on two devices.

The SQL migration has not been applied to a live backend by this project package. Two-device messaging has not been verified here. A green Android build only proves compilation and unit tests, not that the backend has been deployed correctly.

## Not implemented in this revision

- End-to-end encryption. Current message bodies are readable by the Supabase project/database operator. HTTPS/WSS protects transport only.
- Background push notifications or notification routing.
- Offline message outbox and durable local message cache.
- Voice notes, document/video attachments, or media playback.
- One-to-one or group voice/video calling.
- Stories/status updates.
- Message edit, reply/thread, reactions, forwarding, pinning, disappearing messages, or scheduled messages.
- Multi-device session/key management, encrypted key backup, or account recovery beyond Supabase Auth's configured flow.
- User reporting, spam controls, rate-limits, moderation dashboard, data export and account deletion workflows.
- Production monitoring, backups, an uptime SLA, penetration testing, privacy-policy and terms review.

## Why the full feature set cannot be promised as permanently free

The current Supabase Free plan is suitable for a small beta, not a guaranteed always-on public service. Its published quotas include 500 MB database size, 1 GB file storage, 5 GB egress and 50,000 monthly active users; free projects can pause after one week of inactivity. Quotas and plan terms can change. Review the official pricing page before inviting users: https://supabase.com/pricing.

Firebase Cloud Messaging is listed as no-cost, and can be added for background notifications. It still needs a Firebase project and server-side credentials. Those credentials must stay in a trusted server function, never in the Android APK: https://firebase.google.com/pricing.

Voice/video calls use ICE connectivity. STUN helps peers discover candidate network addresses, but some networks require TURN to relay the media. A TURN relay consumes bandwidth and needs a maintained server; a STUN-only implementation cannot promise calls across all mobile networks. References: https://developer.mozilla.org/en-US/docs/Web/API/WebRTC_API/Protocols and https://developers.cloudflare.com/realtime/turn/what-is-turn/.

End-to-end encryption must use a maintained, reviewed protocol implementation and correct device/key lifecycle. It must not be improvised using a homemade AES key exchange. Matrix's Rust SDK includes E2EE support, and Signal publishes libsignal, but either integration is a substantial architecture change that needs compatibility work, key verification/recovery design, test vectors and independent review. References: https://matrixdocs.github.io/docs/sdks/matrix-rust-sdk and https://github.com/signalapp/libsignal.

## Recommended release order

1. Finish and pass backend integration tests and two-device real-network tests.
2. Add a durable local message outbox with encrypted local persistence and retry semantics.
3. Add FCM device registration and a server-side push sender.
4. Add voice notes and general media lifecycle rules (size limits, MIME validation, cleanup and private URLs).
5. Choose and integrate a supported E2EE protocol; perform an external protocol/security review before claiming E2EE.
6. Add calls only after selecting and budgeting for TURN/SFU infrastructure and testing on restrictive carrier networks.
7. Add moderation/reporting, account deletion/export, backup, monitoring, privacy notice and release signing.

## Release language

Until the omitted features and release checks are complete, describe this build as a **backend-connected messaging MVP / beta**, not a complete secure commercial messenger. Do not claim Signal-level security, guaranteed delivery, offline delivery, or universal call reliability.
