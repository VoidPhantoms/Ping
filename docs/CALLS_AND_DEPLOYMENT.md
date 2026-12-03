# Ping 2.2 — cloud calling deployment

This upgrade adds a LiveKit-backed call path to the existing Ping app. The same conversation membership list is used for direct and group calls. Voice and video are both supported by the call UI; group media is routed through LiveKit's SFU. Supabase stores call invitations/state and authorizes membership, while LiveKit carries audio/video media.

## Components and security model

- Android uses the LiveKit Android SDK and its Jetpack Compose components.
- `ping_start_call`, `ping_current_call`, `ping_respond_call`, and `ping_leave_call` are authenticated Postgres RPCs.
- `ping-call-token` validates the caller's Supabase JWT and participant membership under RLS, then creates a short-lived, room-scoped LiveKit token.
- LiveKit API keys and secrets exist only in Supabase Edge Function secrets. They are never included in the APK.
- `ping-push` supports both message and incoming-call webhooks. Push remains optional; in-chat polling is the fallback when FCM is not configured.

LiveKit's Android Compose docs specify the SDK/components installation, JitPack repository and runtime microphone/camera permissions. The Components library provides `RoomScope`, `rememberTracks` and `VideoTrackView`. See the official [Android Compose quickstart](https://docs.livekit.io/transport/sdk-platforms/android-compose/) and [components guide](https://github.com/livekit/components-android).

## 1. Create the managed LiveKit project

Create a LiveKit Cloud project. In its project settings copy the server WebSocket URL, API key and API secret. The URL must begin with `wss://`.

Set the secrets on the existing Supabase project (do not put these into GitHub Android build secrets or Kotlin source):

```sh
supabase secrets set \
  LIVEKIT_URL='wss://YOUR_PROJECT.livekit.cloud' \
  LIVEKIT_API_KEY='YOUR_LIVEKIT_API_KEY' \
  LIVEKIT_API_SECRET='YOUR_LIVEKIT_API_SECRET'
```

## 2. Apply the new migration

Apply `supabase/migrations/202612030003_ping_calls.sql` to the existing Ping database after migrations `202612020001`, `202612030001`, and `202612030002` have been applied. Do not reset, drop, or recreate the existing database. The migration adds call tables, RLS read policies and authenticated RPCs; direct client writes to call tables are revoked.

## 3. Deploy the authenticated token function

From this project directory:

```sh
supabase functions deploy ping-call-token
```

`ping-call-token` has JWT verification enabled. It uses the authenticated user's JWT to verify that their participant row is accepted before minting any LiveKit token. The generated token is limited to the relevant call room and expires after 20 minutes. A participant must ask the endpoint again to obtain a new token after expiry; long-call token renewal is a remaining hardening task.

## 4. Enable incoming-call push (optional)

Deploy the updated push function:

```sh
supabase functions deploy ping-push
```

The function is configured with JWT verification disabled because Supabase Database Webhooks authenticate using the shared `x-ping-webhook-secret` header. Keep `PING_PUSH_WEBHOOK_SECRET` and Firebase service-account values in Supabase secrets only.

In Supabase **Database → Webhooks**, configure two INSERT webhooks pointing to the same `ping-push` function:

1. `public.messages` — preserves generic new-message notifications.
2. `public.ping_calls` — notifies invited conversation members when a call starts.

Both webhooks must include the exact custom header `x-ping-webhook-secret: <same secret configured in Supabase>`.

The Firebase Android app must use the exact package `com.voidphantoms.ping`. Put its `google-services.json` into the local build or inject it through the repository's existing GitHub Actions secret workflow. Do not commit it. The FCM service account's private key must never enter Android source, app resources, or APKs.

Without FCM, users see incoming calls when the relevant chat is open because the app polls call state. With FCM, a notification can open the chat so that the invitation can be displayed. This version does not include a dedicated Android foreground calling service; do not promise persistent call audio after the app is backgrounded, swiped away or the device is locked.

## 5. Build and verify

The Android project targets JDK 17 and Android SDK 36. The LiveKit Android SDK and Compose Components dependencies are declared in `app/build.gradle.kts`; JitPack is added in `settings.gradle.kts`.

Run the workflow or, from Android Studio/Gradle with the Android SDK installed:

```sh
gradle --no-daemon clean testDebugUnitTest assembleDebug
```

Test with at least two real accounts on separate devices and separate networks. Required checks include microphone permission denial/retry, video camera permission denial/retry, outgoing and incoming one-to-one calls, group calls with three or more devices, decline/leave semantics, caller leaving, network change/reconnection, token expiry, notification delivery, and repeated calls in the same chat. Check both Wi-Fi and cellular paths. Do not call the feature production-ready based on source checks alone.

## Current feature boundary

| Capability | Source status in this revision |
|---|---|
| One-to-one voice | Integrated with LiveKit call room path; deployment and device validation required |
| Group voice | Integrated with shared group-room path; deployment and device validation required |
| One-to-one video | Integrated with LiveKit video track UI; deployment and device validation required |
| Group video | Integrated with multi-track UI; deployment and device validation required |
| Incoming call invitation in an open chat | Polling and accept/decline UI integrated |
| Background incoming call notification | Optional FCM webhook/client path integrated; owner setup required |
| Call audio persistence while app is backgrounded/locked | Not implemented; needs an Android foreground-service lifecycle and full device testing |
| Server-side call cleanup for crashed participants | Not implemented; active room/call cleanup and participant heartbeat need production hardening |
| Automatic long-call token renewal | Not implemented; current short-lived token must be renewed on a later release |

## Separate E2EE gate

Ping is **not end-to-end encrypted** in this revision. LiveKit transport encryption or HTTPS does not turn Supabase chat messages into Signal Protocol E2EE. The official Signal `libsignal` repository is licensed AGPL-3.0 and explicitly notes that its libraries are intended for Signal's own clients and external use is unsupported. Before adding it to this app, the owner must make an explicit licensing/distribution decision and accept the required native toolchain/API maintenance. Do not substitute a home-grown encryption layer and label it Signal E2EE. See the [official libsignal repository](https://github.com/signalapp/libsignal).
