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
      .select("id,initiator_device_id,responder_device_id,responder_public_key,status,initiator_confirmed_at,responder_confirmed_at,expires_at")
      .eq("id", body.pairing_id)
      .eq("initiator_device_id", initiator.id)
      .limit(1)
      .maybeSingle();
    if (error || !data) throw new Error("pairing_not_found");
    return Response.json(data);
  } catch (error) {
    const status = error instanceof Error && error.message === "pairing_not_found" ? 404 : 400;
    return Response.json({ error: String(error).replace(/Error: /, "") }, { status });
  }
});
