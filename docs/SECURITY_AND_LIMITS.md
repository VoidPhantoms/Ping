# Security, privacy and release limits

## Included controls

- The Android client accepts only a Supabase project URL and a publishable/anon key. A service-role key is never needed in the APK.
- All product tables have Row Level Security enabled.
- A user can only insert a message as their own authenticated user ID and only in a conversation they belong to.
- Direct/group conversation creation runs through narrow Postgres RPC functions.
- Blocking prevents creation of a new direct chat and message insertion in a shared conversation.
- Storage is private; object paths are scoped to a conversation UUID and storage policies check membership.
- Access and refresh tokens are encrypted with AES-GCM using an Android Keystore key. Tokens are not written to application logs.
- App network connections use HTTPS/WSS only.

## Not yet provided — do not imply otherwise

1. **End-to-end encryption:** messages are stored as readable text in Supabase Postgres. TLS protects transport, but the backend operator/database can access message content. Do not call Ping end-to-end encrypted or Signal-secure.
2. **Background push notifications:** the current app relies on an active Realtime connection while open. FCM registration and a trusted server-side push sender are not configured.
3. **Offline outbox and durable local message database:** an unsent message is not guaranteed to survive app termination or device loss.
4. **Calls/voice notes, video, document transfer, multi-device identity/key management, contact sync, disappearing messages, moderation console, report queues, account deletion, and data export:** not part of this revision.
5. **Production operations:** no SLA, backups on the free plan, independent penetration test, external abuse monitoring, or legal/privacy review is included.

## Before a public launch

- Design and independently review an E2EE protocol; do not invent a custom cryptographic protocol.
- Add FCM device registration and a server-side push sender. Keep service credentials in Edge Function secrets only.
- Add rate limits, report handling, account deletion/export, abuse response, data retention rules, privacy policy, terms and age-appropriate onboarding.
- Add automated backend integration tests, Android UI tests, dependency scanning, signing-key management, Play App Signing and release-channel testing.
- Review Supabase usage and operational limits; the Free plan can pause inactive projects and is not an uptime commitment.
