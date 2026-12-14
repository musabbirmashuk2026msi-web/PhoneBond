import { createClient } from "https://esm.sh/@supabase/supabase-js@2.46.1";
import {
  authenticateDevice,
  enforceDeviceRateLimit,
  getDeviceCredential,
  requireContentLength,
  fromPostgresBytea,
  toPostgresBytea,
} from "../_shared/authorization.ts";

Deno.serve(async (request) => {
  try {
    if (request.method !== "POST") return new Response("method_not_allowed", { status: 405 });
    await requireContentLength(request, 16 * 1024);
    const credential = getDeviceCredential(request);
    const supabase = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, { auth: { persistSession: false } });
    const responder = await authenticateDevice(supabase, credential);
    await enforceDeviceRateLimit(supabase, responder.id, "claim-pairing", 20);
    const body = await request.json();
    if (!/^[a-f0-9]{64}$/.test(body.token_hash) ||
        typeof body.responder_public_key !== "string") throw new Error("invalid_request");
    const tokenHash = Uint8Array.from(body.token_hash.match(/.{2}/g)!.map((byte: string) => Number.parseInt(byte, 16)));
    const publicKey = Uint8Array.from(atob(body.responder_public_key), (c) => c.charCodeAt(0));
    if (publicKey.length < 32 || publicKey.length > 16384) throw new Error("invalid_request");
    const responderDevice = await supabase
      .from("devices")
      .select("public_hybrid_keyset")
      .eq("id", responder.id)
      .is("revoked_at", null)
      .maybeSingle();
    if (responderDevice.error || !responderDevice.data) throw new Error("device_unavailable");
    const registeredResponderKey = fromPostgresBytea(responderDevice.data.public_hybrid_keyset);
    if (registeredResponderKey.length !== publicKey.length ||
        registeredResponderKey.some((byte, index) => byte !== publicKey[index])) {
      throw new Error("device_key_mismatch");
    }
    const { data, error } = await supabase.rpc("claim_pairing_token", {
      p_token_hash: toPostgresBytea(tokenHash),
      p_responder_device_id: responder.id,
      p_responder_public_key: toPostgresBytea(publicKey),
    });
    if (error || !data?.length) throw new Error("pairing_claim_failed");
    const initiatorDevice = await supabase
      .from("devices")
      .select("id,key_version,public_hybrid_keyset,public_signing_keyset,revoked_at")
      .eq("id", data[0].initiator_device_id)
      .is("revoked_at", null)
      .maybeSingle();
    if (initiatorDevice.error || !initiatorDevice.data) throw new Error("initiator_unavailable");
    const sessionInitiatorKey = data[0].initiator_public_key
      ? fromPostgresBytea(data[0].initiator_public_key)
      : null;
    const registeredHybrid = fromPostgresBytea(initiatorDevice.data.public_hybrid_keyset);
    if (!sessionInitiatorKey ||
        sessionInitiatorKey.length !== registeredHybrid.length ||
        sessionInitiatorKey.some((byte, index) => byte !== registeredHybrid[index])) {
      throw new Error("initiator_key_mismatch");
    }
    return Response.json({
      pairing_id: data[0].pairing_id,
      initiator_device_id: data[0].initiator_device_id,
      initiator_key_version: initiatorDevice.data.key_version,
      initiator_public_hybrid_keyset: btoa(String.fromCharCode(...registeredHybrid)),
      initiator_public_signing_keyset: btoa(String.fromCharCode(
        ...fromPostgresBytea(initiatorDevice.data.public_signing_keyset)
      )),
      expires_at: data[0].expires_at,
    });
  } catch (error) {
    return Response.json({ error: String(error).replace(/Error: /, "") }, { status: 400 });
  }
});
