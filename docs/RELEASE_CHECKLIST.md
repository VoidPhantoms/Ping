# Ping release checklist

- [ ] Existing Supabase project migrations are applied in order without resetting data.
- [ ] Account-deletion and status-cleanup Edge Functions are deployed; Cron/Vault cleanup schedule is active.
- [ ] Email provider and confirmation settings are reviewed.
- [ ] GitHub Actions contains only the Supabase URL and publishable key for the client build.
- [ ] `Ping Android build` passes and the debug APK installs on a real device.
- [ ] Two independently registered accounts can find each other and exchange text/media messages.
- [ ] Group roles, adding/removing/leaving and ownership transfer are tested.
- [ ] Abuse reporting, report privacy/rate limits, JSON export and test-account deletion are verified.
- [ ] Offline text/media/edit/reaction retries survive process death and reconnect without duplicates.
- [ ] Status media is physically cleaned after expiry by the scheduled function.
- [ ] Optional Firebase push setup and background delivery are tested.
- [ ] Privacy policy, terms, support contact, moderation response process and data-retention rules are in place before public distribution.
- [ ] Signal Protocol E2EE and voice/video calls remain unimplemented in this source snapshot; do not claim otherwise.
- [ ] Independent security review, release signing and accessibility/performance testing are completed before public distribution.
