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
    await enforceDeviceRateLimit(supabase, recipient.id, "fetch-pending", 60);
    const body = await request.json().catch(() => ({}));
    const limit = Number.isInteger(body.limit) ? Math.max(1, Math.min(body.limit, 100)) : 100;
    const now = new Date();
    const { data, error } = await supabase
      .from("encrypted_messages")
      .select("id,sender_device_id,recipient_device_id,sender_key_version,recipient_key_version,message_type,metadata,ciphertext,signature,issued_at,expires_at")
      .eq("recipient_device_id", recipient.id)
      .is("acknowledged_at", null)
      .gt("expires_at", now.toISOString())
      .order("created_at", { ascending: true })
      .limit(limit);
    if (error) throw new Error("fetch_failed");
    return Response.json({ messages: data ?? [] });
  } catch (error) {
    return Response.json({ error: String(error).replace(/Error: /, "") }, { status: 400 });
  }
});
