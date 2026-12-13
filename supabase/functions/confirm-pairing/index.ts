import { createClient } from "https://esm.sh/@supabase/supabase-js@2.46.1";
import { authenticateDevice, getDeviceCredential, requireContentLength } from "../_shared/authorization.ts";

Deno.serve(async (request) => {
  try {
    if (request.method !== "POST") return new Response("method_not_allowed", { status: 405 });
    await requireContentLength(request, 8 * 1024);
    const credential = getDeviceCredential(request);
    const supabase = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, { auth: { persistSession: false } });
    const actor = await authenticateDevice(supabase, credential);
    const body = await request.json();
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(body.pairing_id) ||
        typeof body.safety_fingerprint !== "string" || body.safety_fingerprint.length > 29) {
      throw new Error("invalid_request");
    }
    const { data: session, error } = await supabase
      .from("pairing_sessions")
      .select("*")
      .eq("id", body.pairing_id)
      .in("status", ["pending", "claimed"])
      .gt("expires_at", new Date().toISOString())
      .limit(1)
      .maybeSingle();
    if (error || !session) throw new Error("pairing_not_found");
    if (session.initiator_device_id !== actor.id && session.responder_device_id !== actor.id) {
      throw new Error("unauthorized_pairing_participant");
    }
    const updates: Record<string, string> = {};
    if (session.initiator_device_id === actor.id) updates.initiator_confirmed_at = new Date().toISOString();
    if (session.responder_device_id === actor.id) updates.responder_confirmed_at = new Date().toISOString();
    updates.updated_at = new Date().toISOString();
    const { data: updated, error: updateError } = await supabase
      .from("pairing_sessions")
      .update(updates)
      .eq("id", body.pairing_id)
      .select("*")
      .maybeSingle();
    if (updateError || !updated) throw new Error("pairing_confirm_failed");
    if (updated.initiator_confirmed_at && updated.responder_confirmed_at) {
      await supabase.from("pairing_sessions").update({ status: "confirmed", updated_at: new Date().toISOString() }).eq("id", body.pairing_id);
      await supabase.from("device_pairs").upsert({
        initiator_device_id: updated.initiator_device_id,
        responder_device_id: updated.responder_device_id,
        initiator_confirmed_at: updated.initiator_confirmed_at,
        responder_confirmed_at: updated.responder_confirmed_at,
        safety_fingerprint: body.safety_fingerprint,
        pairing_session_id: updated.id,
      }, { onConflict: "pairing_session_id" });
    }
    return Response.json({ ok: true, status: updated.initiator_confirmed_at && updated.responder_confirmed_at ? "confirmed" : "claimed" });
  } catch (error) {
    return Response.json({ error: String(error).replace(/Error: /, "") }, { status: 400 });
  }
});
