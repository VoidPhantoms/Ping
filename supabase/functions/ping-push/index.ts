// Supabase Edge Function for Firebase Cloud Messaging HTTP v1.
// Trigger with a Supabase Database Webhook on public.messages INSERT.
// Secrets (never commit values): SUPABASE_URL, SUPABASE_SERVICE_ROLE_KEY,
// PING_PUSH_WEBHOOK_SECRET, FCM_PROJECT_ID, FCM_CLIENT_EMAIL, FCM_PRIVATE_KEY.

import { isRetryableFcmStatus, isUnregisteredFcmToken, sendFcmWithRetry } from "./fcm_delivery.ts";

const encoder = new TextEncoder();
const FCM_MAX_ATTEMPTS = 3;

function base64Url(bytes: Uint8Array): string {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_");
}

function pemToBytes(pem: string): Uint8Array {
  const body = pem.replace(/-----BEGIN PRIVATE KEY-----/g, "")
    .replace(/-----END PRIVATE KEY-----/g, "").replace(/\s/g, "");
  const binary = atob(body);
  return Uint8Array.from(binary, (char) => char.charCodeAt(0));
}

async function getFcmAccessToken(email: string, privateKeyPem: string): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  const header = base64Url(encoder.encode(JSON.stringify({ alg: "RS256", typ: "JWT" })));
  const claim = base64Url(encoder.encode(JSON.stringify({
    iss: email,
    scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: "https://oauth2.googleapis.com/token",
    iat: now,
    exp: now + 3600,
  })));
  const unsigned = `${header}.${claim}`;
  const key = await crypto.subtle.importKey(
    "pkcs8", pemToBytes(privateKeyPem),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"],
  );
  const signature = new Uint8Array(await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, encoder.encode(unsigned)));
  const assertion = `${unsigned}.${base64Url(signature)}`;
  const response = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });
  const data = await response.json();
  if (!response.ok || typeof data.access_token !== "string") {
    throw new Error(`Google OAuth token request failed (${response.status})`);
  }
  return data.access_token;
}

Deno.serve(async (request) => {
  if (request.method !== "POST") return new Response("Method not allowed", { status: 405 });
  const expected = Deno.env.get("PING_PUSH_WEBHOOK_SECRET") ?? "";
  if (!expected || request.headers.get("x-ping-webhook-secret") !== expected) {
    return new Response("Unauthorized", { status: 401 });
  }

  try {
    const payload = await request.json();
    const message = payload?.record ?? payload;
    const conversationId = String(message?.conversation_id ?? "");
    const isCall = message?.media_mode === "voice" || message?.media_mode === "video";
    const senderId = String(isCall ? message?.initiated_by ?? "" : message?.sender_id ?? "");
    const callId = isCall ? String(message?.id ?? "") : "";
    if (!conversationId || !senderId || (message?.deleted_at && !isCall) || (isCall && !callId)) {
      return Response.json({ ignored: true });
    }

    const supabaseUrl = Deno.env.get("SUPABASE_URL")!;
    const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
    const projectId = Deno.env.get("FCM_PROJECT_ID")!;
    const clientEmail = Deno.env.get("FCM_CLIENT_EMAIL")!;
    const privateKey = (Deno.env.get("FCM_PRIVATE_KEY") ?? "").replace(/\\n/g, "\n");
    if (!supabaseUrl || !serviceKey || !projectId || !clientEmail || !privateKey) {
      throw new Error("Ping push function secrets are incomplete");
    }

    const rest = async (path: string) => {
      const result = await fetch(`${supabaseUrl}/rest/v1/${path}`, {
        headers: { apikey: serviceKey, authorization: `Bearer ${serviceKey}` },
      });
      if (!result.ok) throw new Error(`Supabase REST request failed (${result.status})`);
      return await result.json();
    };

    const members = await rest(`conversation_members?select=user_id&conversation_id=eq.${encodeURIComponent(conversationId)}&user_id=neq.${encodeURIComponent(senderId)}`);
    const recipientIds = (members as Array<{ user_id: string }>).map((row) => row.user_id);
    if (recipientIds.length === 0) return Response.json({ sent: 0 });

    const tokens: Array<{ user_id: string; token: string }> = [];
    for (const userId of recipientIds) {
      const rows = await rest(`ping_push_tokens?select=user_id,token&user_id=eq.${encodeURIComponent(userId)}`);
      tokens.push(...rows);
    }
    if (tokens.length === 0) return Response.json({ sent: 0 });

    const accessToken = await getFcmAccessToken(clientEmail, privateKey);
    let sent = 0;
    let temporaryFailures = 0;
    let permanentFailures = 0;
    for (const item of tokens) {
      const response = await sendFcmWithRetry(() => fetch(
        `https://fcm.googleapis.com/v1/projects/${encodeURIComponent(projectId)}/messages:send`,
        {
          method: "POST",
          headers: { authorization: `Bearer ${accessToken}`, "content-type": "application/json" },
          body: JSON.stringify({
          message: {
            token: item.token,
            notification: isCall
              ? { title: "Incoming Ping call", body: message.media_mode === "video" ? "Incoming video call. Tap to open Ping." : "Incoming voice call. Tap to open Ping." }
              : { title: "Ping", body: "You have a new message. Open Ping to read it." },
            data: {
              type: isCall ? "incoming_call" : "message",
              conversation_id: conversationId,
              ...(isCall ? { call_id: callId, call_mode: message.media_mode } : {}),
            },
            android: { priority: "HIGH", notification: {
              channel_id: isCall ? "ping_calls" : "ping_messages",
              click_action: "com.voidphantoms.ping.OPEN_CHAT",
              ...(isCall ? { notification_priority: "PRIORITY_MAX", category: "call" } : {}),
            } },
          },
          }),
        },
      ), FCM_MAX_ATTEMPTS);
      if (response.ok) {
        sent += 1;
      } else {
        const failureText = await response.text();
        if (isUnregisteredFcmToken(response.status, failureText)) {
          const cleanup = await fetch(`${supabaseUrl}/rest/v1/ping_push_tokens?token=eq.${encodeURIComponent(item.token)}`, {
            method: "DELETE", headers: { apikey: serviceKey, authorization: `Bearer ${serviceKey}` },
          });
          if (!cleanup.ok) throw new Error(`Could not remove an unregistered FCM token (${cleanup.status})`);
        } else if (isRetryableFcmStatus(response.status) || response.status === 401 || response.status === 403) {
          temporaryFailures += 1;
          console.error("FCM temporary delivery failure", response.status);
        } else {
          permanentFailures += 1;
          console.error("FCM permanent delivery failure", response.status, failureText.slice(0, 500));
        }
      }
    }
    if (temporaryFailures > 0) {
      return Response.json(
        { error: "Some push deliveries failed temporarily", sent, targets: tokens.length, temporary_failures: temporaryFailures },
        { status: 502 },
      );
    }
    if (permanentFailures > 0) {
      return Response.json(
        { error: "Some push deliveries were rejected permanently", sent, targets: tokens.length, permanent_failures: permanentFailures },
        { status: 422 },
      );
    }
    return Response.json({ sent, targets: tokens.length });
  } catch (error) {
    console.error("Ping push error", error);
    return Response.json({ error: "Push delivery failed" }, { status: 500 });
  }
});
