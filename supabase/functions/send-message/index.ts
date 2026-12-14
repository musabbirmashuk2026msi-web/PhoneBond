import { createClient } from "https://esm.sh/@supabase/supabase-js@2.46.1";
import {
  authenticateDevice,
  getDeviceCredential,
  requireContentLength,
  enforceDeviceRateLimit,
  toPostgresBytea,
} from "../_shared/authorization.ts";

Deno.serve(async (request) => {
  try {
    if (request.method !== "POST") return new Response("method_not_allowed", { status: 405 });
    await requireContentLength(request, 1_200_000);
    const credential = getDeviceCredential(request);
    const supabase = createClient(
      Deno.env.get("SUPABASE_URL")!,
      Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
      { auth: { persistSession: false } }
    );
    const sender = await authenticateDevice(supabase, credential);
    await enforceDeviceRateLimit(supabase, sender.id, "send-message", 120);
    const body = await request.json();
    const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
    if (!uuid.test(body.message_id) || !uuid.test(body.recipient_device_id) ||
        body.sender_key_version !== sender.key_version ||
        typeof body.metadata !== "string" || typeof body.ciphertext !== "string" ||
        typeof body.signature !== "string" || typeof body.message_type !== "string") {
      throw new Error("invalid_request");
    }
    const decode = (value: string, maximum: number) => {
      if (value.length > maximum) throw new Error("request_too_large");
      return Uint8Array.from(atob(value), (char) => char.charCodeAt(0));
    };
    const metadata = decode(body.metadata, 16384);
    const ciphertext = decode(body.ciphertext, 1052672);
    const signature = decode(body.signature, 1024);
    if (ciphertext.length < 1 || signature.length < 1) throw new Error("invalid_request");

    const pair = await supabase
      .from("device_pairs")
      .select("id")
      .or(`and(initiator_device_id.eq.${sender.id},responder_device_id.eq.${body.recipient_device_id}),and(initiator_device_id.eq.${body.recipient_device_id},responder_device_id.eq.${sender.id})`)
      .is("revoked_at", null)
      .limit(1)
      .maybeSingle();
    if (pair.error || !pair.data) throw new Error("recipient_not_paired");

    const recipient = await supabase
      .from("devices")
      .select("id,key_version,revoked_at")
      .eq("id", body.recipient_device_id)
      .is("revoked_at", null)
      .maybeSingle();
    if (recipient.error || !recipient.data ||
        recipient.data.key_version !== body.recipient_key_version) {
      throw new Error("recipient_key_unavailable");
    }

    const issuedAt = new Date();
    const expiresAt = new Date(issuedAt.getTime() + 24 * 60 * 60 * 1000);
    const { data, error } = await supabase.rpc("enqueue_encrypted_message", {
      p_id: body.message_id,
      p_sender_device_id: sender.id,
      p_recipient_device_id: body.recipient_device_id,
      p_sender_key_version: body.sender_key_version,
      p_recipient_key_version: body.recipient_key_version,
      p_message_type: body.message_type,
      p_metadata: toPostgresBytea(metadata),
      p_ciphertext: toPostgresBytea(ciphertext),
      p_signature: toPostgresBytea(signature),
      p_issued_at: issuedAt.toISOString(),
      p_expires_at: expiresAt.toISOString(),
    });
    if (error) throw new Error("send_failed");
    return Response.json({ ok: true, message: data?.[0] ?? { message_id: body.message_id, duplicate: false } });
  } catch (error) {
    const status = error instanceof Error && error.message === "recipient_not_paired" ? 403 : 400;
    return Response.json({ error: String(error).replace(/Error: /, "") }, { status });
  }
});
