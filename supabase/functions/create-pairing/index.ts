import { createClient } from "https://esm.sh/@supabase/supabase-js@2.46.1";
import {
  authenticateDevice,
  enforceDeviceRateLimit,
  getDeviceCredential,
  requireContentLength,
  toPostgresBytea,
} from "../_shared/authorization.ts";

Deno.serve(async (request) => {
  try {
    if (request.method !== "POST") return new Response("method_not_allowed", { status: 405 });
    await requireContentLength(request, 16 * 1024);
    const credential = getDeviceCredential(request);
    const supabase = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, { auth: { persistSession: false } });
    const initiator = await authenticateDevice(supabase, credential);
    await enforceDeviceRateLimit(supabase, initiator.id, "create-pairing", 10);
    const body = await request.json();
    if (typeof body.token_hash !== "string" || !/^[a-f0-9]{64}$/.test(body.token_hash) ||
        typeof body.initiator_public_key !== "string") {
      throw new Error("invalid_request");
    }
    const publicKey = Uint8Array.from(atob(body.initiator_public_key), (c) => c.charCodeAt(0));
    if (publicKey.length < 32 || publicKey.length > 16384) throw new Error("invalid_request");
    const registeredIdentity = await supabase
      .from("devices")
      .select("public_hybrid_keyset,revoked_at")
      .eq("id", initiator.id)
      .is("revoked_at", null)
      .maybeSingle();
    if (registeredIdentity.error || !registeredIdentity.data) throw new Error("device_unavailable");
    const registeredKey = fromPostgresBytea(registeredIdentity.data.public_hybrid_keyset);
    if (registeredKey.length !== publicKey.length ||
        registeredKey.some((byte, index) => byte !== publicKey[index])) {
      throw new Error("device_key_mismatch");
    }
    const pairingId = crypto.randomUUID();
    const now = new Date();
    const expiresAt = new Date(now.getTime() + 10 * 60 * 1000);
    const tokenHash = Uint8Array.from(body.token_hash.match(/.{2}/g)!.map((byte: string) => Number.parseInt(byte, 16)));
    const { error } = await supabase.from("pairing_sessions").insert({
      id: pairingId,
      initiator_device_id: initiator.id,
      token_hash: toPostgresBytea(tokenHash),
      initiator_public_key: toPostgresBytea(publicKey),
      status: "pending",
      expires_at: expiresAt.toISOString(),
    });
    if (error) throw new Error("pairing_create_failed");
    return Response.json({ pairing_id: pairingId, expires_at: expiresAt.toISOString() });
  } catch (error) {
    return Response.json({ error: String(error).replace(/Error: /, "") }, { status: 400 });
  }
});
