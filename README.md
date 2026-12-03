# Ping — native Android messenger

**Current source revision: 1.2.0 (visual redesign + reliability patch).** This is a backend-connected Android messaging MVP, not a fully production-ready commercial messenger. It needs a configured Supabase project and a successful GitHub Actions build before installation.

The interface now follows **Violet Liquid Glass**, adapted from the user's ForgeHouse-Gym website without importing its gym theme: near-black canvas, white/grey typography, violet accent, slow liquid ambience, translucent glass panels and pill controls. Ping's original logo and messaging-first layout are preserved. See `docs/DESIGN_SYSTEM.md`.

Ping is a native Android messaging app built with Kotlin and Jetpack Compose. It uses the supplied Ping artwork as the in-app identity and launcher artwork. The source targets Android 8.0 (API 26) and later, and is designed to build as a debug APK through GitHub Actions.

## What works when connected to Supabase

- Email/password account creation and sign-in.
- Usernames and public-facing profile details (no email address in profile lookup results).
- Exact-username lookup through a restricted database function, rather than exposing the full profiles table.
- Start a direct conversation.
- Create group conversations and message group members.
- Text messages stored in the Supabase Postgres database.
- Image messages uploaded to a private Supabase Storage bucket and served through short-lived signed URLs.
- Realtime message inserts using Supabase Realtime, with a REST refresh fallback if the socket is temporarily unavailable.
- Live typing events, plus a short-lived database fallback for restricted networks.
- Unread counters and conversation read markers.
- Delete your own messages (shown as a deleted-message marker).
- Block another account; blocked pairs cannot start a new direct chat or send into their shared conversations.
- Session credentials encrypted on-device using Android Keystore AES-GCM.
- Animated message entry, typing dots, send-button pulse, and the Violet Liquid Glass visual system inspired by the visual language of the user's own ForgeHouse site.

This is a real backend-connected messaging MVP, not the sample-data-only SendingMe prototype. It still is **not a WhatsApp-equivalent finished commercial product**. The current release does not include end-to-end encryption, background push notifications, voice/video calls, voice notes, multi-device session management, or an offline outbox. Realtime updates are active while the app is open; a closed/backgrounded app will not receive a push notification in this revision.

## Release boundary

The source includes account signup/signin, profiles, exact username search, direct and group conversations, persistent text messages, private image messages, realtime message updates, typing indicators, read markers/unread counts, message soft-delete, blocking, encrypted local session tokens and interaction animations. The full feature boundary and outstanding release gates are listed in `docs/RELEASE_READINESS.md`.

Not yet implemented in this revision: end-to-end encryption, background push notifications, a durable offline outbox, voice notes, calls, Stories/Updates, replies/reactions/forwarding, multi-device key management, account export/deletion and production abuse operations. Do not describe the app as fully complete or E2EE-secure until those items are implemented, tested and independently reviewed.

## Free-stack architecture

- **Android:** Kotlin, Jetpack Compose, OkHttp, Coil, Kotlin Coroutines.
- **Backend:** Supabase Auth, Postgres + Row Level Security, Realtime, and private Storage.
- **Build:** GitHub Actions on Ubuntu; Java 17; Android API 36; Gradle 8.13.

Supabase currently lists a Free plan with 500 MB database size, 1 GB file storage, 5 GB egress and 50,000 monthly active users. Free projects may pause after one week of inactivity, and the plan has no production uptime SLA. Limits and terms can change; check https://supabase.com/pricing before inviting users.

## 1. Create the free backend

1. Create a Supabase account and a new project: https://supabase.com/dashboard.
2. Choose a project name such as `ping-messenger` and a strong database password. Keep that password private.
3. Wait for the database to finish provisioning.
4. Open **SQL Editor → New query**.
5. Open `supabase/migrations/202612020001_ping_core.sql` in this repository, copy the whole file, paste it into the SQL Editor, and run it once.
6. In **Project Settings → API** (or the Project Connect panel), copy the **Project URL** and the **publishable key** (`sb_publishable_…`). The older `anon` public key can also be used if your project still exposes it.
7. Do not copy the `service_role` or secret key into Android, GitHub source files, or a public issue.

The migration creates the profiles, conversation, membership, messages, typing-presence and block tables; their RLS policies; the direct/group chat RPCs; the private image bucket; and Realtime table publication/policies.

### Auth configuration

In Supabase **Authentication → Providers → Email**, enable email/password sign-in. Keep email confirmation enabled for real use. New users must verify their email before signing in if confirmation is required by your project. For a first quick test you can use the email address you control and follow the confirmation link.

## 2. Add GitHub Actions secrets

Create a private GitHub repository named `Ping` (for example `VoidPhantoms/Ping`) and upload the contents of this ZIP with the folder structure intact. Do not upload the ZIP as the only repository file; extract it first so `.github/workflows/android.yml` is at the repository root.

In the repository open **Settings → Secrets and variables → Actions → New repository secret** and add:

| Secret name | Value |
|---|---|
| `PING_SUPABASE_URL` | The Supabase Project URL, e.g. `https://your-project.supabase.co` |
| `PING_SUPABASE_PUBLISHABLE_KEY` | The `sb_publishable_…` key or legacy anon public key |

These are client connection details. Supabase's publishable/anon key is designed for client applications; actual access control comes from Auth and the RLS policies in the migration. Never add the service-role/secret key.

## 3. Build the APK on GitHub

1. Commit the extracted project files to the repository's `main` branch.
2. Open **Actions → Ping Android build**.
3. Select **Run workflow → main → Run workflow**. A push to `main` also starts the workflow automatically.
4. When the workflow has a green check, open the run summary and download the `ping-android-debug` artifact.
5. Extract the artifact ZIP; it contains `app-debug.apk`.
6. Transfer the APK to your Android tablet and install it. For installation, Android may ask you to allow your browser or My Files app to install that file.

If the two Supabase secrets are not added yet, the APK can still compile but it will show a **Connect Ping** setup screen instead of allowing sign-in.

## 4. Test two real accounts

1. Install the same APK on two Android devices (or use two app installs with separate accounts).
2. Create two accounts with distinct usernames and verify both email addresses if confirmation is enabled.
3. Sign in on both devices.
4. On the first device open **People**, enter the second user's exact Ping username, and tap **Message**.
5. Send a text or image. The second device should receive it while the chat is open. Try typing to see the typing indicator.
6. Test a group by choosing **People → New group**, selecting users, and creating the group.
7. Test block/delete using the chat's menu or long-pressing one of your own messages.

## Design direction

See [`docs/DESIGN_SYSTEM.md`](docs/DESIGN_SYSTEM.md) for the colour tokens and component rules, and [`docs/RELEASE_READINESS.md`](docs/RELEASE_READINESS.md) for current feature status and a realistic free-stack release plan.

## Local Android Studio build

Create `local.properties` in the project root (do not commit it):

```properties
sdk.dir=/path/to/your/Android/Sdk
PING_SUPABASE_URL=https://your-project.supabase.co
PING_SUPABASE_PUBLISHABLE_KEY=sb_publishable_your_public_key
```

Then build with Android Studio or a Gradle 8.13 installation:

```bash
gradle assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Important security boundaries

- No Supabase service-role or database password is shipped in this client.
- Table access is controlled by RLS and requires a signed-in user.
- Session access/refresh tokens are encrypted locally using Android Keystore.
- Image objects are private and require membership in the conversation; image URLs expire after one hour.
- HTTPS protects transport to Supabase, but message bodies are stored as readable text in the database. **This revision does not provide end-to-end encryption.** Do not use it for sensitive or private conversations until an independently reviewed E2EE design is implemented.
- RLS and SQL are a security baseline, not a substitute for a full threat model, abuse controls, security testing, backups, monitoring, and a privacy policy before public release.

See `docs/SECURITY_AND_LIMITS.md` before distributing the app.
