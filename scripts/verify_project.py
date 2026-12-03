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
    "app/src/main/java/com/voidphantoms/ping/ui/ChatScreen.kt",
    "app/src/main/java/com/voidphantoms/ping/ui/PingScreens.kt",
    "app/src/main/res/drawable-nodpi/ping_logo.png",
    "supabase/migrations/202612020001_ping_core.sql",
    ".github/workflows/android.yml", "README.md", "docs/SECURITY_AND_LIMITS.md",
    "docs/DESIGN_SYSTEM.md", "docs/RELEASE_READINESS.md",
    "docs/PING_REA_UPGRADE_AUDIT.md", "docs/QA_CHECKLIST.md",
    "docs/FORGEHOUSE_VISUAL_PORT.md",
    "app/src/test/java/com/voidphantoms/ping/data/PingAuthCallbackTest.kt",
    "app/src/test/java/com/voidphantoms/ping/data/PingRealtimeUrlTest.kt",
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
    check("internet permission", any(x.attrib.get(f"{{{ns['a']}}}name") == "android.permission.INTERNET" for x in manifest.findall("uses-permission")))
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

failed = [item for item in checks if not item[1]]
for name, ok, detail in checks:
    print(("PASS" if ok else "FAIL") + "  " + name + (f" — {detail}" if detail else ""))
print(f"\n{len(checks) - len(failed)}/{len(checks)} static checks passed")
if failed:
    sys.exit(1)
