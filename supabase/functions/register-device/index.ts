import { createClient } from "https://esm.sh/@supabase/supabase-js@2.46.1";
import {
  getDeviceCredential,
  sha256Hex,
  requireContentLength,
  hexToBytes,
} from "../_shared/authorization.ts";

Deno.serve(async (request) => {
  try {
    if (request.method !== "POST") return new Response("method_not_allowed", { status: 405 });
    await requireContentLength(request, 32 * 1024);
    const credential = getDeviceCredential(request);
    const body = await request.json();
    if (
      typeof body.device_id !== "string" ||
      !/^[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(body.device_id) ||
      typeof body.name !== "string" ||
      body.name.length < 1 || body.name.length > 64 ||
      typeof body.public_hybrid_keyset !== "string" ||
      typeof body.public_signing_keyset !== "string"
    ) throw new Error("invalid_request");

    const hybrid = Uint8Array.from(atob(body.public_hybrid_keyset), (char) => char.charCodeAt(0));
    const signing = Uint8Array.from(atob(body.public_signing_keyset), (char) => char.charCodeAt(0));
    if (hybrid.length < 32 || hybrid.length > 16384 ||
        signing.length < 32 || signing.length > 16384) {
      throw new Error("invalid_request");
    }

    const supabase = createClient(
      Deno.env.get("SUPABASE_URL")!,
      Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!,
      { auth: { persistSession: false } }
    );
    const { data: existingUser } = await supabase
      .from("users")
      .insert({})
      .select("id")
      .maybeSingle();
    if (!existingUser) throw new Error("registration_failed");

    const credentialHash = await sha256Hex(credential);
    const { data, error } = await supabase
      .from("devices")
      .upsert({
        id: body.device_id,
        user_id: existingUser.id,
        name: body.name,
        public_hybrid_keyset: hybrid,
        public_signing_keyset: signing,
        credential_hash: hexToBytes(credentialHash),
        key_version: 1,
        last_seen_at: new Date().toISOString(),
      }, { onConflict: "id", ignoreDuplicates: false })
      .select("id,name,key_version")
      .maybeSingle();
    if (error) throw new Error("registration_failed");
    return Response.json({ ok: true, device: data });
  } catch (error) {
    const status = error instanceof Error && error.message === "request_too_large" ? 413 : 400;
    return Response.json({ error: String(error).replace(/Error: /, "") }, { status });
  }
});
