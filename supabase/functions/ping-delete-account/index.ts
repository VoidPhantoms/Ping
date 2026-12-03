import { createClient } from "npm:@supabase/supabase-js@2";

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "POST") return Response.json({ error: "Method not allowed" }, { status: 405, headers: cors });

  const url = Deno.env.get("SUPABASE_URL");
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY") ?? Deno.env.get("SUPABASE_PUBLISHABLE_KEY");
  if (!url || !serviceKey || !anonKey) return Response.json({ error: "Server is not configured" }, { status: 500, headers: cors });

  const authorization = req.headers.get("Authorization") ?? "";
  const token = authorization.startsWith("Bearer ") ? authorization.slice(7) : "";
  if (!token) return Response.json({ error: "Sign in again before deleting your account" }, { status: 401, headers: cors });

  const admin = createClient(url, serviceKey, { auth: { autoRefreshToken: false, persistSession: false } });
  const userClient = createClient(url, anonKey, {
    auth: { autoRefreshToken: false, persistSession: false },
    global: { headers: { Authorization: `Bearer ${token}` } },
  });

  try {
    const { data: userResult, error: userError } = await userClient.auth.getUser(token);
    const user = userResult.user;
    if (userError || !user?.id || !user.email) return Response.json({ error: "Your session is invalid. Sign in again." }, { status: 401, headers: cors });

    // Require a recent authenticated sign-in before a destructive account action.
    const lastSignIn = user.last_sign_in_at ? Date.parse(user.last_sign_in_at) : Number.NaN;
    if (!Number.isFinite(lastSignIn) || Date.now() - lastSignIn > 15 * 60 * 1000) {
      return Response.json({ error: "For account safety, sign out and sign in again, then retry account deletion." }, { status: 403, headers: cors });
    }

    const body = await req.json().catch(() => ({}));
    const confirmation = typeof body?.confirm_email === "string" ? body.confirm_email.trim().toLowerCase() : "";
    if (confirmation !== user.email.toLowerCase()) {
      return Response.json({ error: "The confirmation email did not match your signed-in account" }, { status: 400, headers: cors });
    }

    // Remove every object owned by this account, including orphaned uploads, before Auth deletion.
    const { data: owned, error: listError } = await admin.rpc("ping_storage_paths_owned_by", { p_user_id: user.id });
    if (listError) throw new Error(`Could not prepare account media deletion: ${listError.message}`);
    const byBucket = new Map<string, string[]>();
    for (const item of owned ?? []) {
      if (typeof item.bucket_id !== "string" || typeof item.object_name !== "string") continue;
      const group = byBucket.get(item.bucket_id) ?? [];
      group.push(item.object_name);
      byBucket.set(item.bucket_id, group);
    }
    for (const [bucket, paths] of byBucket.entries()) {
      for (let offset = 0; offset < paths.length; offset += 100) {
        const { error } = await admin.storage.from(bucket).remove(paths.slice(offset, offset + 100));
        if (error) throw new Error(`Could not remove account media from ${bucket}: ${error.message}`);
      }
    }

    const { error: deleteError } = await admin.auth.admin.deleteUser(user.id, false);
    if (deleteError) throw new Error(`Account deletion failed: ${deleteError.message}`);
    return Response.json({ ok: true }, { status: 200, headers: cors });
  } catch (error) {
    const message = error instanceof Error ? error.message : "Account deletion failed";
    return Response.json({ error: message }, { status: 500, headers: cors });
  }
});
