import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

const enc = new TextEncoder();
const b64url = (bytes: Uint8Array) =>
  btoa(String.fromCharCode(...bytes)).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_");
const json64 = (value: unknown) => b64url(enc.encode(JSON.stringify(value)));

async function getFcmAccessToken(account: Record<string, string>) {
  const now = Math.floor(Date.now() / 1000);
  const unsigned = [
    json64({ alg: "RS256", typ: "JWT" }),
    json64({
      iss: account.client_email,
      scope: "https://www.googleapis.com/auth/firebase.messaging",
      aud: account.token_uri || "https://oauth2.googleapis.com/token",
      iat: now,
      exp: now + 3600,
    }),
  ].join(".");
  const pem = account.private_key.replace(/\\n/g, "\n");
  const der = Uint8Array.from(atob(pem.replace(/-----BEGIN PRIVATE KEY-----|-----END PRIVATE KEY-----|\s/g, "")), c => c.charCodeAt(0));
  const key = await crypto.subtle.importKey(
    "pkcs8", der,
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false, ["sign"],
  );
  const signature = new Uint8Array(await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, enc.encode(unsigned)));
  const assertion = unsigned + "." + b64url(signature);
  const tokenResponse = await fetch(account.token_uri || "https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });
  const tokenJson = await tokenResponse.json();
  if (!tokenResponse.ok) throw new Error("Google OAuth token request failed: " + JSON.stringify(tokenJson));
  return tokenJson.access_token as string;
}

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  try {
    if (req.method !== "POST") return new Response("Method not allowed", { status: 405, headers: cors });
    const authorization = req.headers.get("Authorization") || "";
    const userJwt = authorization.replace(/^Bearer\s+/i, "");
    if (!userJwt) return Response.json({ error: "Authentication required" }, { status: 401, headers: cors });

    const supabaseUrl = Deno.env.get("SUPABASE_URL")!;
    const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
    const accountRaw = Deno.env.get("FIREBASE_SERVICE_ACCOUNT");
    if (!accountRaw) return Response.json({ error: "FIREBASE_SERVICE_ACCOUNT secret is not configured" }, { status: 503, headers: cors });
    const admin = createClient(supabaseUrl, serviceKey);
    const { data: userData, error: userError } = await admin.auth.getUser(userJwt);
    if (userError || !userData.user) return Response.json({ error: "Invalid session" }, { status: 401, headers: cors });

    const body = await req.json();
    const callId = String(body.call_id || "");
    if (!callId) return Response.json({ error: "call_id is required" }, { status: 400, headers: cors });

    const { data: call, error: callError } = await admin.from("call_sessions")
      .select("id, caller_id, callee_id, call_type, status, conversation_id")
      .eq("id", callId).eq("caller_id", userData.user.id).maybeSingle();
    if (callError || !call || call.status !== "ringing") {
      return Response.json({ error: "Call not found or no longer ringing" }, { status: 404, headers: cors });
    }

    const [{ data: tokens, error: tokenError }, { data: callerProfile }] = await Promise.all([
      admin.from("user_push_tokens").select("fcm_token").eq("user_id", call.callee_id),
      admin.from("profiles").select("display_name").eq("id", call.caller_id).maybeSingle(),
    ]);
    if (tokenError) throw tokenError;
    if (!tokens?.length) return Response.json({ sent: 0, message: "Recipient has no registered device token" }, { headers: cors });

    const account = JSON.parse(accountRaw) as Record<string, string>;
    const accessToken = await getFcmAccessToken(account);
    const projectId = account.project_id || "own-connect";
    const results = await Promise.all(tokens.map(async ({ fcm_token }) => {
      const response = await fetch(`https://fcm.googleapis.com/v1/projects/${projectId}/messages:send`, {
        method: "POST",
        headers: { Authorization: `Bearer ${accessToken}`, "Content-Type": "application/json" },
        body: JSON.stringify({
          message: {
            token: fcm_token,
            data: {
              type: "incoming_call",
              call_id: call.id,
              conversation_id: call.conversation_id,
              caller_id: call.caller_id,
              caller_name: callerProfile?.display_name || "Own Connect member",
              call_type: call.call_type,
            },
            android: { priority: "high", ttl: "45s" },
          },
        }),
      });
      return { ok: response.ok, status: response.status, body: await response.text() };
    }));
    const sent = results.filter(x => x.ok).length;
    return Response.json({ sent, total: results.length, results }, { headers: cors });
  } catch (error) {
    return Response.json({ error: error instanceof Error ? error.message : String(error) }, { status: 500, headers: cors });
  }
});
