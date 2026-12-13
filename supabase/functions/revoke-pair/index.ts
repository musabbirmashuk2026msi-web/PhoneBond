import { createClient } from "https://esm.sh/@supabase/supabase-js@2.46.1";
import {
  authenticateDevice,
  getDeviceCredential,
  requireContentLength,
  enforceDeviceRateLimit,
} from "../_shared/authorization.ts";

Deno.serve(async (request) => {
  try {
    if (request.method !== "POST") return new Response("method_not_allowed", { status: 405 });
    await requireContentLength(request, 16 * 1024);
    const credential = getDeviceCredential(request);
    const supabase = createClient(
      Deno.env.get("SUPABASE_URL")!,
      Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
      { auth: { persistSession: false } }
    );
    const actor = await authenticateDevice(supabase, credential);
    await enforceDeviceRateLimit(supabase, actor.id, "revoke-pair", 10);
    const body = await request.json();
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(body.peer_device_id)) {
      throw new Error("invalid_request");
    }
    const now = new Date().toISOString();
    const pair = await supabase
      .from("device_pairs")
      .select("id")
      .or(`and(initiator_device_id.eq.${actor.id},responder_device_id.eq.${body.peer_device_id}),and(initiator_device_id.eq.${body.peer_device_id},responder_device_id.eq.${actor.id})`)
      .is("revoked_at", null)
      .limit(1)
      .maybeSingle();
    if (pair.error || !pair.data) throw new Error("pair_not_found");
    const { error } = await supabase
      .from("device_pairs")
      .update({ revoked_at: now })
      .eq("id", pair.data.id)
      .is("revoked_at", null);
    if (error) throw new Error("revoke_failed");
    return Response.json({ ok: true, peer_device_id: body.peer_device_id });
  } catch (error) {
    const status = error instanceof Error && error.message === "pair_not_found" ? 404 : 400;
    return Response.json({ error: String(error).replace(/Error: /, "") }, { status });
  }
});
