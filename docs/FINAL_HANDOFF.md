# Ping 2.2 — engineering handoff

Date: 3 December 2026

## Delivery contents

This package is an additive upgrade of the existing Ping Android project. It retains the application ID `com.voidphantoms.ping`, app label, launcher identity and existing Supabase-first architecture.

The source contains the Ping 2.1 messaging/account features and a new LiveKit calling path for one-to-one voice, group voice, one-to-one video and group video. The calling work includes call session/participant tables, RLS read boundaries, authenticated lifecycle RPCs, server-issued room tokens, in-chat invitation handling, audio/video controls, optional FCM invitations, a Kotlin model test file and deployment/QA documentation.

## Verification performed for this package

- `python scripts/verify_project.py`: 207/207 source-pattern checks passed.
- `app/src/main/AndroidManifest.xml`: XML parse passed.
- `.github/workflows/android.yml`: YAML parse passed.
- Manual source review identified and fixed two call edge cases before packaging: declining a call can no longer be undone by a stale response request, and token-issuance failure attempts to release the newly joined call participant.
- Camera hardware is declared optional so voice-capable devices without a camera are not excluded solely by the video permission.

These are source checks, not a compiled build or live integration test.

## Not verified / not delivered as complete

- Android Gradle compilation and JUnit execution were not possible in this environment: Gradle, Android SDK and ADB are absent. No APK is included.
- The new SQL migration has not been executed against a PostgreSQL/Supabase staging database.
- Edge Functions have not been type-checked with Deno or deployed with project secrets. A generic `tsc` invocation reports missing Deno globals and `npm:`-specifier declarations because TypeScript is not a substitute for the Deno runtime; no syntax diagnostics were reported.
- No real-account, multi-device, group-call, network handoff, lock-screen, accessibility or performance test was run.
- The private GitHub repository has not been modified or pushed by this delivery.

## Critical security status

**Signal Protocol end-to-end encryption is not implemented.** Chat messages still use the existing Supabase message model; HTTPS protects transport, not message confidentiality from the backend. The existing AES-GCM implementation encrypts the local offline queue only. Do not advertise this version as end-to-end encrypted.

Signal's official `libsignal` project states that external use is unsupported and its repository is AGPLv3. An explicit licensing decision, a maintained Android/native integration strategy, a full identity/prekey/Double-Ratchet/device lifecycle, encrypted attachment design and independent cryptographic review are required before claiming Signal E2EE.

## Required release gates

1. Apply the new call migration on a staging Supabase project only after confirming the preceding migrations are present.
2. Configure the managed LiveKit project and the `LIVEKIT_URL`, `LIVEKIT_API_KEY` and `LIVEKIT_API_SECRET` Edge Function secrets.
3. Deploy `ping-call-token`; configure the optional `ping-push` webhook and Firebase secrets only if background notifications are needed.
4. Run `gradle --no-daemon clean testDebugUnitTest assembleDebug` using JDK 17 and Android SDK 36.
5. Complete `docs/QA_CHECKLIST.md` and `docs/CALLS_AND_DEPLOYMENT.md` on multiple physical devices and separate networks.
6. Keep the foreground-only call limitation, lack of automatic stale-call cleanup and lack of long-call token renewal visible until those are implemented and tested.
7. Complete and independently review Signal Protocol E2EE before any E2EE claim.

This archive is a development handoff, not a production-ready release or a guarantee of zero defects.
