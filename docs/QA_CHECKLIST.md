# Ping upgrade — verification checklist

## Automated checks

- [ ] `testDebugUnitTest` passes, including `PingRealtimeUrlTest` and `PingAuthCallbackTest`.
- [ ] `assembleDebug` produces `app-debug.apk`.
- [ ] `Ping APK — REA static analysis` completes and publishes `ping-rea-static-analysis`.
- [ ] Review REA's APK package/manifest Evidence, `PingRealtime.connect`, and `PingBackend.completeAuthCallback` output; check all coverage and limitation fields rather than treating an empty result as proof.

## Supabase setup

- [ ] `PING_SUPABASE_URL` is the root project URL only (`https://<project-ref>.supabase.co`).
- [ ] `PING_SUPABASE_PUBLISHABLE_KEY` is the publishable key. No secret/service-role key is in the APK.
- [ ] `com.voidphantoms.ping://auth-callback` is present in Auth → URL Configuration → Redirect URLs.
- [ ] If an email template was customised, it honours `{{ .RedirectTo }}` rather than forcing the Site URL.

## Device tests (two test accounts, two devices)

- [ ] Create two test accounts using distinct usernames and email addresses.
- [ ] Open the confirmation message on the same Android device that has Ping installed; the link opens Ping, the app validates the session, and the correct account profile loads.
- [ ] Sign out and sign in with password on each device.
- [ ] Search each exact username and start a direct chat from both devices.
- [ ] Send text in both directions and verify only one copy appears after the Realtime event and REST recovery.
- [ ] Test sending an image and loading its signed URL from the other member account.
- [ ] Test typing indication, conversation ordering, read/unread counts and soft deletion.
- [ ] Test that a non-member account cannot read the conversation, messages or private image objects.
- [ ] Send a burst of several messages and confirm incoming Realtime rows appear once without repeated full-history fetches for each event.
- [ ] Test blocking: a blocked pair cannot start or continue sending in the protected conversation.
- [ ] Background Ping, resume it, switch network off/on, and verify reconnect/recovery without duplicate messages.
- [ ] Repeat on a small phone viewport and the user's Samsung tablet; check keyboard, Back, rotation, font scaling and TalkBack.
- [ ] Check that the low-opacity nebula backdrop remains subtle, does not reduce text contrast, and does not cause visible frame drops or excess battery use.

## Release decision

A green GitHub build proves only the build and checks configured in that workflow passed. REA output is static analysis, not a runtime security certification. Do not claim production readiness or end-to-end encryption until a reviewed threat model, server authorization tests, device tests, release signing/privacy review and (for E2EE) a properly audited protocol and key lifecycle are completed.


## Violet Liquid Glass visual checks

- [ ] Black background and violet ambience render behind sign-in, inbox, people, profile and chat.
- [ ] Glass panels retain readable text and visible boundaries in bright and dim environments.
- [ ] Auth mode selector, primary actions and bottom navigation remain comfortably tappable.
- [ ] Incoming messages remain neutral; outgoing messages use the violet-tinted bubble.
- [ ] Scroll, typing, image picking and text entry remain smooth while the ambient background is active.
- [ ] No ForgeHouse/gym branding, wording or fitness imagery appears in Ping.
- [ ] Test animation and battery impact on the target Samsung device, including reduced-motion accessibility settings.
