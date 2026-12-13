import { createClient } from "https://esm.sh/@supabase/supabase-js@2.46.1";
import { authenticateDevice, enforceDeviceRateLimit, getDeviceCredential, requireContentLength } from "../_shared/authorization.ts";

Deno.serve(async (request) => {
  try {
    if (request.method !== "POST") return new Response("method_not_allowed", { status: 405 });
    await requireContentLength(request, 8 * 1024);
    const credential = getDeviceCredential(request);
    const supabase = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, { auth: { persistSession: false } });
    const initiator = await authenticateDevice(supabase, credential);
    await enforceDeviceRateLimit(supabase, initiator.id, "get-pairing-status", 120);
    const body = await request.json();
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(body.pairing_id)) throw new Error("invalid_request");
    const { data, error } = await supabase
      .from("pairing_sessions")
      .select("id,initiator_device_id,responder_device_id,status,initiator_confirmed_at,responder_confirmed_at,expires_at")
      .eq("id", body.pairing_id)
      .or(`initiator_device_id.eq.${initiator.id},responder_device_id.eq.${initiator.id}`)
      .limit(1)
      .maybeSingle();
    if (error || !data) throw new Error("pairing_not_found");
    const peerDeviceId = data.initiator_device_id === initiator.id
      ? data.responder_device_id
      : data.initiator_device_id;
    if (!peerDeviceId) return Response.json({ ...data, peer_device_id: null });
    const peer = await supabase
      .from("devices")
      .select("id,name,key_version,public_hybrid_keyset,public_signing_keyset,revoked_at")
      .eq("id", peerDeviceId)
      .is("revoked_at", null)
      .maybeSingle();
    if (peer.error || !peer.data) throw new Error("peer_unavailable");
    const decodeBytea = (value: string) => {
      const hex = value.startsWith("\\x") ? value.slice(2) : value;
      if (!/^(?:[0-9a-f]{2})+$/i.test(hex)) throw new Error("invalid_peer_key");
      return Uint8Array.from(hex.match(/.{2}/g)!, (byte) => Number.parseInt(byte, 16));
    };
    const encodeBase64 = (bytes: Uint8Array) =>
      btoa(String.fromCharCode(...bytes));
    return Response.json({
      ...data,
      peer_device_id: peer.data.id,
      peer_name: peer.data.name,
      peer_key_version: peer.data.key_version,
      peer_public_hybrid_keyset: encodeBase64(decodeBytea(peer.data.public_hybrid_keyset)),
      peer_public_signing_keyset: encodeBase64(decodeBytea(peer.data.public_signing_keyset)),
    });
  } catch (error) {
    const status = error instanceof Error && error.message === "pairing_not_found" ? 404 : 400;
    return Response.json({ error: String(error).replace(/Error: /, "") }, { status });
  }
});
