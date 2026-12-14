import { createClient } from "https://esm.sh/@supabase/supabase-js@2.46.1";
import {
  getDeviceCredential,
  sha256Hex,
  requireContentLength,
  hexToBytes,
  fromPostgresBytea,
  toPostgresBytea,
} from "../_shared/authorization.ts";

function equalHash(leftValue: string, right: Uint8Array): boolean {
  const left = fromPostgresBytea(leftValue);
  if (left.length !== right.length) return false;
  let mismatch = 0;
  for (let i = 0; i < left.length; i++) mismatch |= left[i] ^ right[i];
  return mismatch === 0;
}

Deno.serve(async (request) => {
  try {
    if (request.method !== "POST") return new Response("method_not_allowed", { status: 405 });
    await requireContentLength(request, 32 * 1024);
    const credential = getDeviceCredential(request);
    const body = await request.json();
    if (
      typeof body.device_id !== "string" ||
      !/^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(body.device_id) ||
      typeof body.name !== "string" ||
      body.name.length < 1 || body.name.length > 64 ||
      typeof body.public_hybrid_keyset !== "string" ||
      typeof body.public_signing_keyset !== "string"
    ) throw new Error("invalid_request");

    const hybrid = Uint8Array.from(atob(body.public_hybrid_keyset), (char) => char.charCodeAt(0));
    const signing = Uint8Array.from(atob(body.public_signing_keyset), (char) => char.charCodeAt(0));
    const fcmTokenHash = typeof body.fcm_token_hash === "string"
      ? hexToBytes(body.fcm_token_hash)
      : null;
    if (hybrid.length < 32 || hybrid.length > 16384 ||
        signing.length < 32 || signing.length > 16384) {
      throw new Error("invalid_request");
    }

    const supabase = createClient(
      Deno.env.get("SUPABASE_URL")!,
      Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
      { auth: { persistSession: false } }
    );
    const credentialHash = await sha256Hex(credential);
    const digest = hexToBytes(credentialHash);
    const { data: existing, error: existingError } = await supabase
      .from("devices")
      .select("id,user_id,credential_hash,revoked_at")
      .eq("id", body.device_id)
      .maybeSingle();
    if (existingError) throw new Error("registration_failed");
    if (existing) {
      if (existing.revoked_at || !equalHash(existing.credential_hash, digest)) {
        throw new Error("device_id_conflict");
      }
      const { error } = await supabase
        .from("devices")
        .update({
          name: body.name,
          public_hybrid_keyset: toPostgresBytea(hybrid),
          public_signing_keyset: toPostgresBytea(signing),
          ...(fcmTokenHash ? { fcm_token_hash: toPostgresBytea(fcmTokenHash) } : {}),
          last_seen_at: new Date().toISOString(),
        })
        .eq("id", body.device_id)
        .eq("credential_hash", toPostgresBytea(digest));
      if (error) throw new Error("registration_failed");
      return Response.json({ ok: true, device: { id: body.device_id } });
    }

    const { data: user, error: userError } = await supabase
      .from("users")
      .insert({})
      .select("id")
      .single();
    if (userError || !user) throw new Error("registration_failed");

    const { error } = await supabase
      .from("devices")
      .insert({
        id: body.device_id,
        user_id: user.id,
        name: body.name,
        public_hybrid_keyset: toPostgresBytea(hybrid),
        public_signing_keyset: toPostgresBytea(signing),
        credential_hash: toPostgresBytea(digest),
        key_version: 1,
        ...(fcmTokenHash ? { fcm_token_hash: toPostgresBytea(fcmTokenHash) } : {}),
        last_seen_at: new Date().toISOString(),
      });
    if (error) throw new Error("registration_failed");
    return Response.json({ ok: true, device: { id: body.device_id } });
  } catch (error) {
    const status = error instanceof Error && error.message === "request_too_large" ? 413 : 400;
    return Response.json({ error: String(error).replace(/Error: /, "") }, { status });
  }
});
