// Issue short-lived LiveKit room credentials only to authenticated call participants.
// Secrets are configured with `supabase secrets set`; never put them in the Android app.
import { createClient } from "npm:@supabase/supabase-js@2";
import { AccessToken } from "npm:livekit-server-sdk@2.20.1";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, apikey, content-type, x-client-info",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

function json(data: unknown, status = 200): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: { ...corsHeaders, "content-type": "application/json; charset=utf-8", "cache-control": "no-store" },
  });
}

Deno.serve(async (request) => {
  if (request.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (request.method !== "POST") return json({ error: "Method not allowed" }, 405);

  try {
    const authorization = request.headers.get("authorization") ?? "";
    const bearer = authorization.match(/^Bearer\s+(.+)$/i)?.[1];
    if (!bearer) return json({ error: "Sign in to join this call." }, 401);

    const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
    const anonKey = Deno.env.get("SUPABASE_ANON_KEY") ?? Deno.env.get("SUPABASE_PUBLISHABLE_KEY") ?? "";
    const livekitUrl = Deno.env.get("LIVEKIT_URL") ?? "";
    const livekitApiKey = Deno.env.get("LIVEKIT_API_KEY") ?? "";
    const livekitApiSecret = Deno.env.get("LIVEKIT_API_SECRET") ?? "";
    if (!supabaseUrl || !anonKey || !livekitUrl.startsWith("wss://") || !livekitApiKey || !livekitApiSecret) {
      console.error("Call token service configuration is incomplete");
      return json({ error: "Calling is not configured on the server yet." }, 503);
    }

    const userClient = createClient(supabaseUrl, anonKey, {
      global: { headers: { Authorization: `Bearer ${bearer}` } },
      auth: { autoRefreshToken: false, persistSession: false },
    });
    const { data: authData, error: authError } = await userClient.auth.getUser(bearer);
    if (authError || !authData.user) return json({ error: "Your session is invalid. Sign in again." }, 401);

    const body = await request.json().catch(() => ({}));
    const callId = typeof body?.call_id === "string" ? body.call_id : "";
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(callId)) {
      return json({ error: "A valid call ID is required." }, 400);
    }

    // These queries run under the caller's JWT and RLS, not the service role.
    const { data: participant, error: participantError } = await userClient
      .from("ping_call_participants")
      .select("response")
      .eq("call_id", callId)
      .eq("user_id", authData.user.id)
      .maybeSingle();
    if (participantError || !participant || participant.response !== "accepted") {
      return json({ error: "You are not an accepted participant in this call." }, 403);
    }

    const { data: call, error: callError } = await userClient
      .from("ping_calls")
      .select("room_name,status")
      .eq("id", callId)
      .maybeSingle();
    if (callError || !call || !["ringing", "active"].includes(call.status)) {
      return json({ error: "This call is no longer available." }, 410);
    }

    const metadata = authData.user.user_metadata ?? {};
    const displayName = String(metadata.display_name ?? metadata.username ?? "Ping user").slice(0, 80);
    const token = new AccessToken(livekitApiKey, livekitApiSecret, {
      identity: authData.user.id,
      name: displayName,
      ttl: "20m",
    });
    token.addGrant({
      roomJoin: true,
      room: call.room_name,
      canPublish: true,
      canSubscribe: true,
      canPublishData: true,
    });

    return json({
      server_url: livekitUrl,
      participant_token: await token.toJwt(),
      room_name: call.room_name,
    });
  } catch (error) {
    console.error("Ping call token issue failed", error);
    return json({ error: "Unable to prepare this call. Please try again." }, 500);
  }
});
