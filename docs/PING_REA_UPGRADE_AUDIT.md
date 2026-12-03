# Ping — REA engineering audit and implementation record

**Prepared:** 3 December 2026  
**Target:** the user's own Ping Android app and its separate Ping Supabase project  
**Primary evidence:** uploaded `Ping_Android_Source_1.1.0_Beta` source archive; previous `ENGINEERING_AUDIT.md`, `REPO_RESEARCH.md`, `FEATURE_MATRIX.md`, `VALIDATION_STATUS.md`, `BUILD_AND_TEST.md`, and `DESIGN_SYSTEM.md`; official REA source/docs; Supabase Auth documentation.  
**Authorization boundary:** this work modifies only Ping. No WhatsApp/Telegram account, private API, protected endpoint, third-party APK, private traffic or access control was accessed or bypassed.

## 1. Executive result

Two user-visible launch blockers and two quality upgrades are addressed in this patch:

- Chat opening failed because the Realtime client created a `wss://` URL and then passed it into OkHttp's `toHttpUrl()` parser, which expects HTTP(S). The patch now constructs a validated HTTPS WebSocket handshake URL and passes it to `OkHttpClient.newWebSocket()`; OkHttp performs the protocol upgrade.
- Email confirmation previously returned the user to `http://localhost:3000` because Ping did not supply an app redirect URL during sign-up. The patch supplies a registered custom callback URL, adds its Android intent filter, parses the Supabase token fragment, validates the access token against `/auth/v1/user`, and saves the resulting session through the existing Android Keystore-backed encrypted session store.

The chat data path now merges each Realtime row directly and uses slower REST reconciliation instead of downloading the full conversation after every incoming event. The current palette also gains a low-alpha static nebula backdrop on the auth, inbox and chat surfaces. The patch adds regression tests and a CI workflow that statically inspects the actual built APK with REA/JADX after a successful Android build.

This is a **targeted reliability and verification upgrade**, not a claim that Ping is now a finished top-ranked production messenger. It has not yet been applied to the private GitHub repository or run through its Android build/device tests in this environment.

## 2. REA repository identity and inspection

### Canonical upstream

The user-supplied URL `ReverseEngineeringAI/Reverse-Engineering-Anything` did not resolve as the upstream repository in this inspection. The official README identifies the canonical source as:

- Repository: <https://github.com/morluto/rea>
- Website: <https://rea.tools/>
- npm package: `rea-agents`
- Inspected release: `7.0.0`, released 30 November 2026
- License: MIT for REA-authored code; third-party tools and fixtures keep their own licences/notices.

The official README explicitly directs users to `morluto/rea`, `rea.tools`, or `rea-agents`; avoid similarly named copies unless provenance is verified.

### Repository areas inspected

The inspection covered:

- `README.md` and `package.json` for identity, usage, package metadata and runtime requirements.
- `docs/getting-started/installation.md`, `docs/getting-started/cli.md`, and `docs/getting-started/mcp-prompts.md` for setup, command use, Evidence handling and investigation prompt inventory.
- `docs/guides/android/android-analysis.md`, `docs/guides/android/adb-device-analysis.md`, and `docs/reference/supported-targets.md` for Android APK analysis prerequisites, commands and limits.
- `docs/ci-analysis.md` and `examples/github-actions/rea-analysis.yml` for the documented CI pattern.
- `src/cli/androidCommands.ts` for the Android CLI command surface.
- `src/application/android/AndroidAnalysisService.ts` for shared request validation, provider execution and Evidence composition.
- `src/android/JadxProvider.ts`, `src/android/JadxConfiguration.ts`, `src/android/JadxSession.ts`, `src/android/JadxMcpTransport.ts`, and `src/android/JadxRelease.ts` for provider/session execution, prerequisites and pinned engine metadata.
- `bridge/android/ReaJadxBridge.java` for the Java bridge to JADX.

### REA architecture and methodology

REA exposes the same analysis workflows through a CLI and MCP server. In the Android path, the CLI registers a command, a shared application service validates/adopts the caller-selected APK, and a provider invokes the pinned headless JADX engine through a bridge. Results are returned as artifact-bound Evidence, retaining the original request, provider identity, APK identity/digest, coverage and limitations. The intended workflow is question-driven: inspect a package, discover exact class names, inspect a class/method, trace references, keep observations separate from inferences, and record unresolved questions.

This is more than a generic decompiler wrapper, but it is not an automatic app clone. The documentation explicitly warns that decompiled code is derived evidence, class/method names can be ambiguous, direct references do not resolve all dynamic dispatch/reflection, and a successful static report does not establish runtime behaviour.

### Relevant official Android capabilities

The inspected Android CLI supports:

- `rea inspect-android-package <apk>` — package, SDK, permissions and decoded manifest/component declarations.
- `rea search-android-classes <apk> <query>` — find exact class names.
- `rea inspect-android-class <apk> <class>` — inspect a class/member inventory.
- `rea inspect-android-method <apk> <class> <method>` — decompile a selected method; ambiguous overloads require an explicit index.
- `rea trace-android-references <apk> <class>` — inspect static using-node/direct DEX invoke relationships.

Android analysis requires a supported Node version, a full JDK with `jdk.compiler`, `procps` on Linux, and the JADX engine release pinned by REA. The current documented Node requirements include Node 22.23.4+, 24.22.1+, or 26.12.1+. REA's inspected JADX release is `0.8.0`, with SHA-256 `4b9a01c23845c123c217840182d2b5f2c26a7ca20dec3d08810b310fc80a2372`.

**Static-analysis limitations:** REA's JADX Android workflow does not execute the APK, validate runtime messaging, establish APK authenticity/signature validity, handle all split APK/AAB arrangements, capture device UI, prove backend permissions, or guarantee complete semantics for reflective/dynamic calls. Its runtime/device-analysis family is separate and requires a caller-authorised ADB/device. These limitations remain explicit in the reports.

## 3. Ping source findings

The uploaded source archive is Kotlin + Jetpack Compose, with a small Supabase REST/Auth/Storage client, OkHttp transport and Android Keystore-backed session storage. The SQL migration creates profiles, conversations, memberships, messages, typing presence, blocks, RLS policies, RPC functions, Realtime topic policies and a private `ping-media` storage bucket.

Source-level functionality includes email/password auth, exact username lookup, direct/group chats, text and image messages, message deletion markers, unread/read markers, blocking, typing and Realtime message events. These are source-level capabilities; not all have been proven operational in a live multi-device test.

The previous audit and feature matrix were used as context. The original supplied Ping logo, backend design and messaging-first information architecture are preserved. The old “After Hours” palette has been replaced by the ForgeHouse-inspired “Violet Liquid Glass” system documented below; no gym branding or content is used.

## 4. Confirmed defects and implementation

### 4.1 Realtime WebSocket parser crash

**Observed source defect:**

1. Convert the project URL prefix from `https://` to `wss://`.
2. Append `/realtime/v1/websocket`.
3. Call `.toHttpUrl()` on that `wss://` URL.

OkHttp's `HttpUrl` parser rejects `wss://`. The replacement helper validates a root HTTPS Supabase Project URL (not `/rest/v1`, `/auth/v1` or another path), appends `/realtime/v1/websocket`, and adds `apikey` and `vsn=1.0.0` as query parameters. `newWebSocket()` performs the WebSocket upgrade. `PingBackend.isConfigured` now applies the same root-URL rule so a pasted Data API REST endpoint is not incorrectly treated as a valid project URL. The Phoenix channel/join/subscription logic and existing callbacks are otherwise retained.

`PingBackend.isConfigured` now applies the same root-URL rule, so a pasted Data API REST endpoint is not incorrectly treated as a valid project URL. New `PingRealtimeUrlTest` cases cover the expected HTTPS handshake path/query and reject a REST endpoint, non-HTTPS URL, or missing publishable key.

### 4.2 Supabase email confirmation returning to localhost

**Observed source defect:**

Ping posted to `/auth/v1/signup` without a `redirect_to` parameter. Supabase uses its configured Site URL when no redirect override is supplied; a new project commonly starts with `http://localhost:3000` as the default. The user's observed confirmation URL contained an access-token/refresh-token fragment and `type=signup`, consistent with this implicit session response.

**Implementation:**

- Sign-up requests `redirect_to=com.voidphantoms.ping://auth-callback`.
- The manifest declares a matching VIEW/BROWSABLE intent filter and `singleTop` launch mode.
- MainActivity handles both a cold-start intent and `onNewIntent` when Ping is already open.
- A pure-JVM parser validates the exact scheme/host, reads query or fragment parameters, rejects missing/expired tokens, and avoids echoing the full callback URL into error messages.
- The backend calls Supabase `/auth/v1/user` with the access token, verifies a real account identity, then persists the session using the existing encrypted store.
- The auth screen communicates that the user must open the confirmation link on the same device.

`PingAuthCallbackTest` covers token fragments, query parameters, invalid redirect origins, missing refresh tokens and Supabase error responses.

**Required dashboard configuration:** add `com.voidphantoms.ping://auth-callback` to the Ping project's Authentication → URL Configuration → Redirect URLs list. A redirect URL must be allowed by Supabase. If the confirmation email template was customised to use `.SiteURL`, review it for the redirect-aware `.RedirectTo` variable. Old confirmation emails already sent with `localhost:3000` must be replaced by a newly generated confirmation email.

**Flow limitation:** this implementation matches the implicit token-fragment flow observed in the user's URL. It does not implement the PKCE `?code=` exchange. If the project is later switched to PKCE, update the client before enabling that flow. For a public release, verified HTTPS Android App Links are a stronger origin-binding option than a custom URI scheme.


### 4.3 Realtime event and REST recovery efficiency

The original chat screen downloaded the entire conversation after every Realtime `INSERT`, then also performed a REST reconciliation about every 5.4 seconds while connected, plus a typing-presence query every 1.8 seconds. That creates avoidable REST traffic as message volume rises.

The updated callback converts the event's `record` directly to `PingMessage` and merges it by ID. Incoming messages trigger a read-marker update; self-sent rows do not. REST becomes a recovery path: every four seconds while disconnected, and every 32 seconds while Realtime is connected. Typing REST fallback runs every eight seconds, while the Realtime broadcast remains the immediate path. These are source-level scheduling changes; actual request-volume and battery improvements still require device/network measurement.

### 4.4 Violet Liquid Glass surface treatment

`PingAmbientBackdrop` now creates two slowly drifting, low-alpha radial light fields on native Compose Canvas, over the reference site's near-black `#0A0A0A` base. `Modifier.pingGlass` provides translucent linear-fill panels with a subtle white border and modest elevation. The auth selector, primary buttons, inbox/person rows, profile panel, bottom navigation and chat chrome use pill/rounded glass surfaces. Outgoing bubbles receive a restrained violet tint; incoming bubbles remain neutral. No additional runtime dependency is required, and the supplied Ping logo is unchanged.

## 5. REA CI workflow

`.github/workflows/ping-rea-analysis.yml` listens for a completed `Ping Android build` workflow on `main` and proceeds only when that build succeeded. It:

1. Downloads the exact `ping-android-debug` artifact and computes an APK SHA-256.
2. Sets up Node `24.22.1`, a full JDK/compiler and `procps`.
3. Installs `rea-agents@7.0.0` into the runner's temporary directory.
4. Downloads the pinned `jadx-headless-mcp 0.8.0` JAR and verifies its SHA-256 against REA's release metadata.
5. Runs REA against the APK package/manifest, `PingRealtime`, its `connect` method, `PingBackend`, and `completeAuthCallback`.
6. Uploads Evidence, stderr and APK digest diagnostics as `ping-rea-static-analysis` for seven days.

The job requests read-only `actions` and `contents` permissions. It does not use Supabase service-role credentials or add REA as a production app dependency. The `rea-agents` npm version is pinned; transitive package lock integrity is not guaranteed by that one version pin, which is acceptable for this optional analysis lane but can be hardened later with a reviewed lockfile.

## 6. Free-tool and dependency decisions

No paid SDK or service is introduced. Existing Android dependencies remain unchanged. The patch uses the project's existing OkHttp, Android SDK/Compose, Kotlin/JUnit setup, GitHub Actions and Supabase free project. REA is installed only in the analysis runner. `rea-agents`, JDK, JADX and GitHub Actions usage remain subject to their licences and free-tier quotas; GitHub Actions minutes and Supabase limits are not unlimited.

Do not add Firebase just to fix Realtime. Firebase Cloud Messaging may later be considered as a push-notification transport while Supabase remains the database/auth system, but FCM/push delivery is not implemented here.

## 7. Security review notes

- Only the Supabase publishable key belongs in the APK. Never ship the service-role/secret key or database password.
- Callback tokens are treated as bearer credentials: the app does not log or echo the incoming callback URL and verifies the access token with Supabase before storing a session.
- The local session remains protected by Android Keystore AES-GCM storage.
- RLS and Realtime topic policies still need adversarial tests with two unrelated accounts and a group, including blocked-user behaviour and storage object isolation.
- There is no end-to-end encryption implementation or managed E2EE key lifecycle. TLS plus Supabase access control is not E2EE; do not advertise Ping as an E2EE messenger.
- Do not reverse-engineer third-party private services or copy proprietary WhatsApp/Telegram code. Use public feature behaviour and docs as product benchmarks; inspect any third-party binary only when the user has explicit permission to do so.

## 8. Known gaps / next engineering stages

| Area | Current position | Next validation or implementation |
|---|---|---|
| Live messaging | Source implements DB writes and Realtime events | Two-account/two-device send/receive, reconnect and background/resume tests |
| Offline delivery | No durable local queue proven | Add local message store/outbox, retry/idempotency and conflict policy |
| Push notifications | Not implemented | Evaluate FCM with a server-side notification trigger/Edge Function; define privacy and token lifecycle |
| End-to-end encryption | Not implemented | Threat model, audited protocol, identity/key verification, multi-device design; no home-grown crypto |
| Group member directory | Current migration exposes constrained member rows; no comprehensive member-list UX demonstrated | Add a narrowly scoped member-list RPC and membership tests if required by product UI |
| Media lifecycle | Private bucket and signed URLs present | Test file-size/MIME/ownership boundaries and cleanup of orphaned objects |
| Accessibility | Compose labels exist in source | TalkBack, font scaling, contrast and touch target tests on device |
| Release hardening | Debug APK only | Release signing, Play integrity/privacy policy review, crash reporting and account-deletion policy |
| UI polish | ForgeHouse-inspired Violet Liquid Glass styles are implemented in Compose source | Rebuild and review real tablet/phone renders, battery impact and contrast before release |

## 9. Validation status in this environment

- Uploaded source archive ZIP integrity: passed.
- Previous REA patch ZIP integrity: passed before expansion.
- Merged 1.2.0 source package: `scripts/verify_project.py` passed 80/80 static checks.
- Source comparison: confirmed the old Realtime `wss://`/`toHttpUrl()` defect.
- Local Kotlin compiler, full JDK 21, Node 22.16.0 and Python are present.
- Node 22.16.0 is below REA's documented 22.23.4 minimum for the Node 22 line; the GitHub workflow provisions supported Node 24.22.1.
- Gradle and Android SDK/ADB are not installed in this container, so the new 1.2.0 source has not been assembled into an APK here.
- The private Ping repository was not retrievable through the connected GitHub integration (404), so no commit/push was made. The final archive is a complete project package for the repository owner to apply.
- No two-device live-messaging test was run in this container.
- The Android build, unit tests under Gradle, REA APK analysis and physical-device/two-device runtime tests remain to be run by the repository's Actions runner and on the user's devices.

Do not mark the patch as production verified until all of those checks pass.


## 8. ForgeHouse visual language port (3 December 2026)

The user's public `VoidPhantoms/ForgeHouse-Gym` source was inspected for its visual design only. The CSS establishes a `#0A0A0A` near-black base, white/grey type, violet `#7C4DFF` accent, translucent glass panels, pill buttons and segmented controls, and a liquid WebGL metaball backdrop. Ping now adopts those visual principles in native Jetpack Compose: two slowly drifting radial ambient fields on Canvas, reusable glass panel modifier, pill auth selector and primary actions, glass-styled list/profile/navigation/chat chrome, and violet-tinted outgoing bubbles.

No gym wording, brand mark, photos, fitness sections, trainers, class schedules, pricing or gym functions were copied. Ping's own supplied logo remains unchanged. The website's WebGL shader and pointer-following cursor effects were not embedded; the native two-field Canvas approximation is intentionally lower-cost for phones and has no touch interception.

This change updates the design system to **Violet Liquid Glass**. It does not alter Supabase schema or messaging feature behavior. Real-device performance, contrast, TalkBack and font-scaling checks remain release gates.
