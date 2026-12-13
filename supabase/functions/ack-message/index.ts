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
    const recipient = await authenticateDevice(supabase, credential);
    await enforceDeviceRateLimit(supabase, recipient.id, "ack-message", 300);
    const body = await request.json();
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(body.message_id)) {
      throw new Error("invalid_request");
    }
    const now = new Date().toISOString();
    const { error } = await supabase
      .from("encrypted_messages")
      .update({ acknowledged_at: now })
      .eq("id", body.message_id)
      .eq("recipient_device_id", recipient.id)
      .is("acknowledged_at", null);
    if (error) throw new Error("ack_failed");
    return Response.json({ ok: true, message_id: body.message_id });
  } catch (error) {
    return Response.json({ error: String(error).replace(/Error: /, "") }, { status: 400 });
  }
});
