import { createClient } from "npm:@supabase/supabase-js@2";

Deno.serve(async (req: Request) => {
  if (req.method !== "POST") return Response.json({ error: "Method not allowed" }, { status: 405 });
  const expected = Deno.env.get("PING_STATUS_CLEANUP_SECRET") ?? "";
  const received = (req.headers.get("Authorization") ?? "").replace(/^Bearer\s+/i, "");
  if (expected.length < 32 || received !== expected) return Response.json({ error: "Unauthorized" }, { status: 401 });

  const url = Deno.env.get("SUPABASE_URL");
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!url || !serviceKey) return Response.json({ error: "Server is not configured" }, { status: 500 });
  const admin = createClient(url, serviceKey, { auth: { autoRefreshToken: false, persistSession: false } });

  try {
    const { data: expired, error: queryError } = await admin.from("ping_statuses")
      .select("id,media_path").lte("expires_at", new Date().toISOString()).limit(500);
    if (queryError) throw queryError;
    const paths = (expired ?? []).map((row) => row.media_path).filter((path): path is string =>
      typeof path === "string" && path.startsWith("status/") && !path.includes(".."));

    for (let offset = 0; offset < paths.length; offset += 100) {
      const { error } = await admin.storage.from("ping-media").remove(paths.slice(offset, offset + 100));
      if (error) throw error;
    }

    const ids = (expired ?? []).map((row) => row.id).filter((id): id is string => typeof id === "string");
    if (ids.length) {
      const { error } = await admin.from("ping_statuses").delete().in("id", ids);
      if (error) throw error;
    }
    return Response.json({ ok: true, expired_statuses: ids.length, removed_media: paths.length });
  } catch (error) {
    const message = error instanceof Error ? error.message : "Status cleanup failed";
    return Response.json({ error: message }, { status: 500 });
  }
});
