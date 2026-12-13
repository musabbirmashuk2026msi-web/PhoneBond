import { createClient } from "https://esm.sh/@supabase/supabase-js@2.46.1";
import { authenticateDevice, enforceDeviceRateLimit, getDeviceCredential, requireContentLength } from "../_shared/authorization.ts";

Deno.serve(async (request) => {
  try {
    if (request.method !== "POST") return new Response("method_not_allowed", { status: 405 });
    await requireContentLength(request, 8 * 1024);
    const credential = getDeviceCredential(request);
    const supabase = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, { auth: { persistSession: false } });
    const actor = await authenticateDevice(supabase, credential);
    await enforceDeviceRateLimit(supabase, actor.id, "cancel-pairing", 10);
    const body = await request.json();
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(body.pairing_id)) throw new Error("invalid_request");
    const { data: session, error: sessionError } = await supabase
      .from("pairing_sessions")
      .select("initiator_device_id,responder_device_id,status")
      .eq("id", body.pairing_id)
      .limit(1)
      .maybeSingle();
    if (sessionError || !session ||
        (session.initiator_device_id !== actor.id && session.responder_device_id !== actor.id)) {
      throw new Error("pairing_not_found");
    }
    if (session.status !== "pending" && session.status !== "claimed") {
      throw new Error("pairing_not_cancellable");
    }
    const { data: cancelled, error: cancelError } = await supabase
      .from("pairing_sessions")
      .update({ status: "cancelled", updated_at: new Date().toISOString() })
      .eq("id", body.pairing_id)
      .in("status", ["pending", "claimed"])
      .select("id")
      .maybeSingle();
    if (cancelError || !cancelled) throw new Error("pairing_cancel_failed");
    return Response.json({ ok: true });
  } catch (error) {
    return Response.json({ error: String(error).replace(/Error: /, "") }, { status: 400 });
  }
});
