import { createClient } from "https://esm.sh/@supabase/supabase-js@2.46.1";
import {
  authenticateDevice,
  enforceDeviceRateLimit,
  getDeviceCredential,
  requireContentLength,
} from "../_shared/authorization.ts";

Deno.serve(async (request) => {
  try {
    if (request.method !== "POST") return new Response("method_not_allowed", { status: 405 });
    await requireContentLength(request, 8 * 1024);
    const credential = getDeviceCredential(request);
    const supabase = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, { auth: { persistSession: false } });
    const actor = await authenticateDevice(supabase, credential);
    await enforceDeviceRateLimit(supabase, actor.id, "confirm-pairing", 10);
    const body = await request.json();
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(body.pairing_id) ||
        typeof body.safety_fingerprint !== "string" || body.safety_fingerprint.length > 29) {
      throw new Error("invalid_request");
    }
    const { data: status, error } = await supabase.rpc("confirm_pairing_session", {
      p_pairing_id: body.pairing_id,
      p_device_id: actor.id,
      p_safety_fingerprint: body.safety_fingerprint,
    });
    if (error || typeof status !== "string") throw new Error("pairing_confirm_failed");
    return Response.json({ ok: status === "confirmed", status });
  } catch (error) {
    return Response.json({ error: String(error).replace(/Error: /, "") }, { status: 400 });
  }
});
