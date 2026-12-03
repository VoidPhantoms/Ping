#!/usr/bin/env python3
"""Static integrity checks for the Ping Android source package."""
from pathlib import Path
import re
import struct
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
checks = []

def check(name: str, condition: bool, detail: str = "") -> None:
    checks.append((name, bool(condition), detail))

required = [
    "settings.gradle.kts", "build.gradle.kts", "app/build.gradle.kts",
    "app/src/main/AndroidManifest.xml", "app/src/main/java/com/voidphantoms/ping/MainActivity.kt",
    "app/src/main/java/com/voidphantoms/ping/data/PingBackend.kt",
    "app/src/main/java/com/voidphantoms/ping/data/PingRealtime.kt",
    "app/src/main/java/com/voidphantoms/ping/data/PingAuthCallback.kt",
    "app/src/main/java/com/voidphantoms/ping/data/SecureSessionStore.kt",
    "app/src/main/java/com/voidphantoms/ping/data/PingOfflineStore.kt",
    "app/src/main/java/com/voidphantoms/ping/data/PingMessageSyncWorker.kt",
    "app/src/main/java/com/voidphantoms/ping/data/PingPushMessagingService.kt",
    "app/src/main/java/com/voidphantoms/ping/ui/ChatScreen.kt",
    "app/src/main/java/com/voidphantoms/ping/ui/PingScreens.kt",
    "app/src/main/res/drawable-nodpi/ping_logo.png",
    "supabase/migrations/202612020001_ping_core.sql",
    "supabase/migrations/202612030001_ping_2_features.sql",
    "supabase/migrations/202612030002_ping_account_groups.sql",
    "supabase/migrations/202612030003_ping_calls.sql",
    "supabase/functions/ping-push/index.ts",
    "supabase/functions/ping-delete-account/index.ts",
    "supabase/functions/ping-cleanup-status/index.ts",
    "supabase/functions/ping-call-token/index.ts",
    "supabase/config.toml",
    "docs/PING_2_1_GROUPS_REPORTS_ACCOUNT.md",
    ".github/workflows/android.yml", "README.md", "docs/SECURITY_AND_LIMITS.md",
    "docs/PING_2_UPGRADE.md",
    "docs/DESIGN_SYSTEM.md", "docs/RELEASE_READINESS.md",
    "docs/PING_REA_UPGRADE_AUDIT.md", "docs/QA_CHECKLIST.md",
    "docs/FORGEHOUSE_VISUAL_PORT.md",
    "app/src/test/java/com/voidphantoms/ping/data/PingAuthCallbackTest.kt",
    "app/src/test/java/com/voidphantoms/ping/data/PingRealtimeUrlTest.kt",
    "app/src/test/java/com/voidphantoms/ping/data/PingCallModelTest.kt",
]
for file in required:
    check(f"required file: {file}", (ROOT / file).is_file())

manifest_path = ROOT / "app/src/main/AndroidManifest.xml"
try:
    manifest = ET.parse(manifest_path).getroot()
    ns = {"a": "http://schemas.android.com/apk/res/android"}
    app = manifest.find("application")
    activity = app.find("activity") if app is not None else None
    check("manifest parses", True)
    check("launcher label Ping", app is not None and app.attrib.get(f"{{{ns['a']}}}label") == "Ping")
    permission_names = {x.attrib.get(f"{{{ns['a']}}}name") for x in manifest.findall("uses-permission")}
    check("internet permission", "android.permission.INTERNET" in permission_names)
    check("voice recording permission", "android.permission.RECORD_AUDIO" in permission_names)
    check("video camera permission", "android.permission.CAMERA" in permission_names)
    check("camera feature is optional for voice-only devices", any(x.attrib.get(f"{{{ns['a']}}}name") == "android.hardware.camera" and x.attrib.get(f"{{{ns['a']}}}required") == "false" for x in manifest.findall("uses-feature")))
    check("notification permission declared", "android.permission.POST_NOTIFICATIONS" in permission_names)
    services = manifest.findall("application/service")
    check("Firebase messaging service declared", any(x.attrib.get(f"{{{ns['a']}}}name", "").endswith("PingPushMessagingService") for x in services))
    check("exported launcher activity", activity is not None and activity.attrib.get(f"{{{ns['a']}}}exported") == "true")
except Exception as exc:
    check("manifest parses", False, str(exc))

logo = ROOT / "app/src/main/res/drawable-nodpi/ping_logo.png"
try:
    data = logo.read_bytes()
    valid = data[:8] == b"\x89PNG\r\n\x1a\n"
    width, height = struct.unpack(">II", data[16:24]) if valid else (0, 0)
    check("uploaded PNG logo is valid", valid and width > 500 and height > 500, f"{width}x{height}")
except Exception as exc:
    check("uploaded PNG logo is valid", False, str(exc))

sql = (ROOT / "supabase/migrations/202612020001_ping_core.sql").read_text(encoding="utf-8")
for table in ["profiles", "conversations", "conversation_members", "messages", "typing_presence", "user_blocks"]:
    check(f"RLS enabled for {table}", bool(re.search(rf"alter table public\.{table} enable row level security", sql, re.I)))
check("private storage bucket configured", "values ('ping-media', 'ping-media', false" in sql)
check("direct chat RPC present", "function public.create_direct_conversation" in sql)
check("exact username lookup RPC present", "function public.ping_search_people(p_username text)" in sql)
check("own profile RPC present", "function public.ping_my_profile()" in sql)
check("profile rows are not globally visible", "using (id = (select auth.uid()))" in sql and "using (true)" not in sql.split("create policy \"Users read their own profile\"", 1)[0])
check("group chat RPC present", "function public.create_group_conversation" in sql)
check("conversation listing RPC present", "function public.list_my_conversations" in sql)
check("Realtime publication present", "alter publication supabase_realtime add table public.messages" in sql)
check("Realtime private topic policies present", "realtime.topic()" in sql and "for select to authenticated" in sql)
check("block-aware message policy present", "ping_conversation_has_blocked_pair" in sql)
check("block helper binds sender to authenticated user", "p_sender_id = (select auth.uid())" in sql)
check("no callable public block-state probe RPC", "create or replace function public.ping_is_blocked" not in sql and "grant execute on function public.ping_is_blocked" not in sql)
check("typing writes go through restricted RPC", "ping_set_typing" in sql and "grant execute on function public.ping_set_typing(uuid, boolean) to authenticated" in sql)
realtime = (ROOT / "app/src/main/java/com/voidphantoms/ping/data/PingRealtime.kt").read_text(encoding="utf-8")
check("Realtime channel join carries both refs", '"join_ref", joinRef' in realtime and '"join_ref", join)' in realtime)
check("Realtime token refresh event is supported", '"event", "access_token"' in realtime and "refreshAccessToken" in realtime)
check("Realtime reconnect backoff resets only after channel join", "retrySeconds = 1" in realtime and 'payload?.optString("status") == "ok"' in realtime)
check("stable AndroidX Lifecycle version", "lifecycle-runtime-ktx:2.10.0" in (ROOT / "app/build.gradle.kts").read_text())
theme = (ROOT / "app/src/main/java/com/voidphantoms/ping/ui/PingTheme.kt").read_text(encoding="utf-8")
check("ForgeHouse-inspired black foundation", "0xFF0A0A0A" in theme)
check("Violet accent matches source design", "0xFF7C4DFF" in theme and "0xFFB9A2FF" in theme)
check("liquid ambient Canvas background", "PingAmbientBackdrop" in theme and "drawCircle" in theme and "radialGradient" in theme)
check("reusable translucent glass component", "fun Modifier.pingGlass" in theme and "Color.White.copy(alpha = 0.095f)" in theme)
check("Android system bars match black theme", "#0A0A0A" in (ROOT / "app/src/main/res/values/styles.xml").read_text(encoding="utf-8"))

auth_callback = (ROOT / "app/src/main/java/com/voidphantoms/ping/data/PingAuthCallback.kt").read_text(encoding="utf-8")
check("auth callback uses registered Ping scheme", "com.voidphantoms.ping://auth-callback" in auth_callback)
check("auth callback validates tokens before session restore", "completeAuthCallback" in (ROOT / "app/src/main/java/com/voidphantoms/ping/data/PingBackend.kt").read_text(encoding="utf-8"))
check("manifest registers auth callback deep link", "auth-callback" in (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8"))
check("app source contains no ForgeHouse brand content", "forgehouse" not in "\n".join(x.read_text(encoding="utf-8") for x in (ROOT / "app/src/main/java").rglob("*.kt") if x.name != "PingTheme.kt").lower())

backend = (ROOT / "app/src/main/java/com/voidphantoms/ping/data/PingBackend.kt").read_text(encoding="utf-8")
for feature, pattern in [
    ("Own-profile RPC", "rpc/ping_my_profile"),
    ("Exact username RPC", "rpc/ping_search_people"),
    ("Auth signup", "auth/v1/signup"),
    ("Auth password sign-in", "grant_type=password"),
    ("REST message insertion", "rest/v1/messages"),
    ("private image upload", "storage/v1/object/ping-media"),
    ("typing presence", "rest/v1/typing_presence"),
    ("block action", "rest/v1/user_blocks"),
    ("Keystore session store", "SecureSessionStore"),
]:
    check(f"backend feature: {feature}", pattern in backend or (ROOT / "app/src/main/java/com/voidphantoms/ping/data/SecureSessionStore.kt").read_text(encoding="utf-8").find(pattern) >= 0)

chat = (ROOT / "app/src/main/java/com/voidphantoms/ping/ui/ChatScreen.kt").read_text(encoding="utf-8")
check("typing animation exists", "TypingPill" in chat and "typing" in chat)
check("message entrance animation exists", "slideInVertically" in chat and "fadeIn" in chat)
check("send pulse animation exists", "sendPulse" in chat)
check("image picker exists", "ActivityResultContracts.GetContent" in chat)
check("no empty send handler stub", "TODO" not in chat and "sendCurrentMessage" not in chat)

workflow = (ROOT / ".github/workflows/android.yml").read_text(encoding="utf-8")
check("workflow has manual trigger", "workflow_dispatch:" in workflow)
check("workflow uses current Android SDK setup action", "android-actions/setup-android@v4" in workflow)
check("workflow builds debug APK", "assembleDebug" in workflow)
check("workflow uploads artifact", "actions/upload-artifact@v4" in workflow)
check("workflow does not request secret service key", "SERVICE_ROLE" not in workflow.upper())

# Client sources must never contain the Supabase service-role or database secret key value.
client_text = "\n".join(p.read_text(encoding="utf-8") for p in (ROOT / "app/src/main/java").rglob("*.kt"))
check("no service-role key hardcoded in Android sources", "service_role" not in client_text.lower() and "sb_secret_" not in client_text.lower())

# Ping 2.0 source and migration checks. These are static checks, not runtime proof.
feature_sql_path = ROOT / "supabase/migrations/202612030001_ping_2_features.sql"
feature_sql = feature_sql_path.read_text(encoding="utf-8") if feature_sql_path.exists() else ""
for table in ["message_reactions", "message_stars", "ping_statuses", "ping_push_tokens"]:
    check(f"Ping 2 RLS enabled for {table}", bool(re.search(rf"alter table public\.{table} enable row level security", feature_sql, re.I)))
for function_name in ["ping_send_text", "ping_toggle_pin", "ping_search_messages", "ping_list_statuses", "ping_can_view_status"]:
    check(f"Ping 2 database function: {function_name}", f"function public.{function_name}" in feature_sql)
check("message attachment metadata columns granted", "grant insert (attachment_name, attachment_mime, attachment_size)" in feature_sql)
check("attachment storage remains private", "values ('ping-media','ping-media',false,26214400" in feature_sql)
check("message types include files, audio and video", all(v in feature_sql for v in ["'file'", "'audio'", "'video'"]))
check("status lifetime is 24 hours", "interval '24 hours'" in feature_sql)
check("status visibility is conversation-scoped", "ping_can_view_status(user_id)" in feature_sql)
check("feature migration is rerunnable for attachment constraint", "drop constraint if exists messages_attachment_shape_check" in feature_sql)
check("feature migration replaces its own Storage policies safely", 'drop policy if exists "Ping members upload conversation media"' in feature_sql and 'drop policy if exists "Ping members view conversation media"' in feature_sql)

backend = (ROOT / "app/src/main/java/com/voidphantoms/ping/data/PingBackend.kt").read_text(encoding="utf-8")
check("one image upload method only", backend.count("fun uploadImageAndSend(") == 1)
for label, token in [
    ("idempotent text RPC", "rpc/ping_send_text"),
    ("message editing", "fun editOwnMessage"),
    ("message pinning", "fun pinMessage"),
    ("reaction retrieval", "fun loadReactions"),
    ("saved message operation", "rest/v1/message_stars"),
    ("server message search", "rpc/ping_search_messages"),
    ("status list", "rpc/ping_list_statuses"),
    ("private multi-format upload", "fun uploadFileAndSend"),
    ("push token registration", "fun registerPushToken"),
]:
    check(f"Ping 2 backend: {label}", token in backend)

offline = (ROOT / "app/src/main/java/com/voidphantoms/ping/data/PingOfflineStore.kt").read_text(encoding="utf-8")
worker = (ROOT / "app/src/main/java/com/voidphantoms/ping/data/PingMessageSyncWorker.kt").read_text(encoding="utf-8")
check("offline outbox encrypts text with AES-GCM", "AES/GCM/NoPadding" in offline and "AndroidKeyStore" in offline)
check("offline outbox stores pending rows in SQLite", "CREATE TABLE pending_text" in offline)
check("offline action table persists media, edits and reactions", "CREATE TABLE IF NOT EXISTS pending_actions" in offline and all(k in offline for k in ['"media"', '"edit"', '"reaction"']))
check("offline action payloads and media bytes use AES-GCM", "content_cipher" in offline and "encryptBytes(bytes)" in offline and "AES/GCM/NoPadding" in offline)
check("worker retries offline media, edits and reactions", all(token in worker for token in ['"media"', '"edit"', '"reaction"', "backend.setReaction", "backend.editOwnMessage", "backend.uploadFileAndSend"]))
check("WorkManager retries with network constraint", "NetworkType.CONNECTED" in worker and "Result.retry()" in worker)
check("outbox retry reuses idempotency nonce", "clientNonce = pending.nonce" in worker)
check("media upload uses stable retry nonce", '.put("attachment_size", bytes.size).put("client_nonce", clientNonce)' in backend and 'val path = "$conversationId/$safeName"' in backend)
check("offline outbox preserves reply references", "replyToId = pending.replyToId" in worker and "reply_to_id TEXT" in offline)
check("offline media metadata is restored without decrypting file blobs", "pendingMediaFor(userId: String, conversationId: String)" in offline and "length(content_cipher)" in offline)
check("offline media bubbles are restored and replaced after server acknowledgement", "queuedMediaForChat" in chat and "isPending = true" in chat and 'byId.remove("local-$nonce")' in chat)
check("new pending work is appended safely", "ExistingWorkPolicy.APPEND_OR_REPLACE" in worker)
check("status media uses shared-contact visibility", "ping_can_view_status(s.user_id)" in feature_sql)


chat = (ROOT / "app/src/main/java/com/voidphantoms/ping/ui/ChatScreen.kt").read_text(encoding="utf-8")
for label, token in [
    ("group management dialog", "PingGroupManagerDialog"),
    ("group member leave action", "backend.removeGroupMember(conversationId, currentUserId)"),
    ("report sender from group/message context", "reportMessageId = actionMessage.id"),
    ("message reply actions", "Replying to"),
    ("message editing UI", "Edit message"),
    ("cross-chat forwarding UI", "Forward to chat"),
    ("pin UI", "Pin message"),
    ("save message UI", "Save / unsave"),
    ("emoji reaction UI", 'listOf("👍"'),
    ("voice note recorder", "MediaRecorder"),
    ("file picker", "ActivityResultContracts.OpenDocument"),
    ("offline pending messages restored", "queuedForChat"),
]:
    check(f"Ping 2 chat UI: {label}", token in chat)
screens = (ROOT / "app/src/main/java/com/voidphantoms/ping/ui/PingScreens.kt").read_text(encoding="utf-8")
check("updates/status screen exists", "private fun UpdatesScreen" in screens)
check("message search UI exists", "backend.searchMessages(filter)" in screens)
check("runtime notification permission requested", "Manifest.permission.POST_NOTIFICATIONS" in screens)
check("app version is 2.2.0", 'versionName = "2.2.0"' in (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8"))
check("existing package id preserved", 'applicationId = "com.voidphantoms.ping"' in (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8"))

# Ping 2.1: group roles, abuse reports, data export/deletion and status media expiry.
account_sql = (ROOT / "supabase/migrations/202612030002_ping_account_groups.sql").read_text(encoding="utf-8")
for function_name in ["ping_group_members", "ping_group_rename", "ping_group_add_members", "ping_group_remove_member", "ping_group_set_admin", "ping_group_transfer_owner", "ping_report_user", "ping_export_my_data", "ping_storage_paths_owned_by"]:
    check(f"Ping 2.1 SQL function: {function_name}", f"function public.{function_name}" in account_sql)
check("group role constraint supports owner/admin/member", "role in ('owner','admin','member')" in account_sql)
check("group removal rejects non-members", "You are not a member of this group" in account_sql)
check("report inserts cannot bypass rate-limited RPC", "revoke insert, update, delete on public.ping_user_reports from authenticated" in account_sql and "ping_report_user" in account_sql)
check("report RPC enforces three-per-day rate limit", ">=3" in account_sql and "interval '24 hours'" in account_sql)
check("account storage inventory RPC is service-role-only", "from public, anon, authenticated" in account_sql and "to service_role" in account_sql)
check("group/account migration preserves existing schema rather than resetting", "drop table public." not in account_sql.lower() and "truncate" not in account_sql.lower())

account_fn = (ROOT / "supabase/functions/ping-delete-account/index.ts").read_text(encoding="utf-8")
cleanup_fn = (ROOT / "supabase/functions/ping-cleanup-status/index.ts").read_text(encoding="utf-8")
function_config = (ROOT / "supabase/config.toml").read_text(encoding="utf-8")
check("account deletion verifies authenticated user and email", "auth.getUser(token)" in account_fn and "confirm_email" in account_fn)
check("account deletion requires fresh sign-in", "15 * 60 * 1000" in account_fn and "last_sign_in_at" in account_fn)
check("account deletion keeps service role server-side", "SUPABASE_SERVICE_ROLE_KEY" in account_fn and "service_role" not in client_text.lower())
check("account deletion removes owned media through Storage API", "ping_storage_paths_owned_by" in account_fn and ".storage.from(bucket).remove" in account_fn)
check("status cleanup deletes media through Storage API", "PING_STATUS_CLEANUP_SECRET" in cleanup_fn and '.storage.from("ping-media").remove' in cleanup_fn)
check("status cleanup removes expired rows", 'lte("expires_at"' in cleanup_fn and '.from("ping_statuses").delete()' in cleanup_fn)
check("cleanup function requires explicit secret", "verify_jwt = false" in function_config and "PING_STATUS_CLEANUP_SECRET" in cleanup_fn)
account_ui = (ROOT / "app/src/main/java/com/voidphantoms/ping/ui/PingScreens.kt").read_text(encoding="utf-8")
check("profile offers JSON account export", "Export my data (JSON)" in account_ui and 'CreateDocument("application/json")' in account_ui)
check("profile offers account deletion", "Delete my account" in account_ui and "backend.deleteMyAccount(deleteEmail)" in account_ui)
check("status expiry schedule documented", "pg_cron" in (ROOT / "docs/PING_2_1_GROUPS_REPORTS_ACCOUNT.md").read_text(encoding="utf-8") and "*/15 * * * *" in (ROOT / "docs/PING_2_1_GROUPS_REPORTS_ACCOUNT.md").read_text(encoding="utf-8"))
check("Signal Protocol E2EE remains explicitly unimplemented", "signal protocol" in (ROOT / "docs/RELEASE_READINESS.md").read_text(encoding="utf-8").lower() and "not implemented" in (ROOT / "docs/RELEASE_READINESS.md").read_text(encoding="utf-8").lower())

push = (ROOT / "supabase/functions/ping-push/index.ts").read_text(encoding="utf-8")
check("push function authenticates webhook secret", 'x-ping-webhook-secret' in push and "PING_PUSH_WEBHOOK_SECRET" in push)
check("push function uses Firebase HTTP v1", "fcm.googleapis.com/v1/projects" in push)
check("push body does not disclose message content", 'body: "You have a new message. Open Ping to read it."' in push and "const preview =" not in push)
check("Firebase config is not committed", "app/google-services.json" in (ROOT / ".gitignore").read_text(encoding="utf-8"))
check("CI supports optional Firebase config secret", "FIREBASE_GOOGLE_SERVICES_JSON_BASE64" in workflow and "base64 --decode" in workflow)
main_activity = (ROOT / "app/src/main/java/com/voidphantoms/ping/MainActivity.kt").read_text(encoding="utf-8")
check("push tap routes to a conversation", "ping_conversation_id" in main_activity and "notificationConversationId" in main_activity)
check("FCM background click action is registered", "com.voidphantoms.ping.OPEN_CHAT" in push and "click_action" in push and "com.voidphantoms.ping.OPEN_CHAT" in (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8"))

# Ping 2.2 cloud calling integration. Presence checks are not a build or runtime test.
call_sql = (ROOT / "supabase/migrations/202612030003_ping_calls.sql").read_text(encoding="utf-8")
for table_name in ["ping_calls", "ping_call_participants"]:
    check(f"call table {table_name} has RLS", bool(re.search(rf"alter table public\.{table_name} enable row level security", call_sql, re.I)))
for function_name in ["ping_start_call", "ping_current_call", "ping_get_call", "ping_respond_call", "ping_leave_call"]:
    check(f"call lifecycle RPC: {function_name}", f"function public.{function_name}" in call_sql)
check("call start serialized per conversation", "pg_advisory_xact_lock" in call_sql)
check("declined call invitations cannot be re-accepted", "v_response <> 'ringing'" in call_sql and "This invitation is no longer active" in call_sql)
check("client cannot directly write call tables", "revoke all on public.ping_calls from anon, authenticated" in call_sql and "revoke all on public.ping_call_participants from anon, authenticated" in call_sql)
check("call API wrappers present", all(v in backend for v in ["rpc/ping_start_call", "rpc/ping_current_call", "rpc/ping_respond_call", "functions/v1/ping-call-token", "rpc/ping_leave_call"]))
check("LiveKit SDK dependency present", "io.livekit:livekit-android:2.31.0" in (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8"))
check("LiveKit Compose dependency present", "livekit-android-compose-components:2.4.2" in (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8"))
check("call UI has voice and video actions", all(v in chat for v in ["requestCallPermissions(\"voice\")", "requestCallPermissions(\"video\")"]))
check("call UI includes incoming accept/decline and media controls", all(v in chat for v in ["backend.respondToCall", "Text(\"Answer\"", "Text(\"Decline\"", "setMicrophoneEnabled", "setCameraEnabled"]))
check("failed call token issuance cleans up the call participant", "joinedCall?.let" in chat and "backend.leaveCall(failedCall.callId)" in chat)
check("LiveKit token endpoint requires accepted RLS participant", "participant.response !== \"accepted\"" in (ROOT / "supabase/functions/ping-call-token/index.ts").read_text(encoding="utf-8"))
check("LiveKit secret is not part of Android source", "LIVEKIT_API_SECRET" not in client_text)
check("call push notification path is supported", "incoming_call" in (ROOT / "supabase/functions/ping-push/index.ts").read_text(encoding="utf-8") and "ping_calls" in (ROOT / "README.md").read_text(encoding="utf-8"))


failed = [item for item in checks if not item[1]]
for name, ok, detail in checks:
    print(("PASS" if ok else "FAIL") + "  " + name + (f" — {detail}" if detail else ""))
print(f"\n{len(checks) - len(failed)}/{len(checks)} static checks passed")
if failed:
    sys.exit(1)
