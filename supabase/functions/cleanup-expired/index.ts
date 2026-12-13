import { createClient } from "https://esm.sh/@supabase/supabase-js@2.46.1";

Deno.serve(async (request) => {
  try {
    if (request.method !== "POST") return new Response("method_not_allowed", { status: 405 });
    if (request.headers.get("authorization") !== `Bearer ${Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")}`) {
      return Response.json({ error: "unauthorized" }, { status: 401 });
    }
    const supabase = createClient(
      Deno.env.get("SUPABASE_URL")!,
      Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
      { auth: { persistSession: false } }
    );
    const now = new Date().toISOString();
    const { error: messageError } = await supabase
      .from("encrypted_messages")
      .delete()
      .lt("expires_at", now);
    if (messageError) throw new Error("message_cleanup_failed");
    const { error: pairError } = await supabase
      .from("pairing_sessions")
      .update({ status: "expired", updated_at: now })
      .lt("expires_at", now)
      .in("status", ["pending", "claimed"]);
    if (pairError) throw new Error("pairing_cleanup_failed");
    return Response.json({ ok: true });
  } catch (error) {
    return Response.json({ error: String(error).replace(/Error: /, "") }, { status: 400 });
  }
});
