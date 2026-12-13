const encoder = new TextEncoder();

export async function sha256Hex(value: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", encoder.encode(value));
  return Array.from(new Uint8Array(digest))
    .map((byte) => byte.toString(16).padStart(2, "0"))
    .join("");
}

export async function sha256Bytes(value: Uint8Array): Promise<Uint8Array> {
  const digest = await crypto.subtle.digest("SHA-256", value);
  return new Uint8Array(digest);
}

export function toPostgresBytea(value: Uint8Array): string {
  return `\\x${Array.from(value).map((byte) => byte.toString(16).padStart(2, "0")).join("")}`;
}

export function fromPostgresBytea(value: string): Uint8Array {
  const hex = value.startsWith("\\x") ? value.slice(2) : value;
  if (!/^(?:[0-9a-f]{2})+$/i.test(hex)) throw new Error("invalid_bytea");
  return Uint8Array.from(hex.match(/.{2}/g)!, (byte) => Number.parseInt(byte, 16));
}

export function requireContentLength(request: Request, maximum = 256 * 1024): Promise<void> {
  const value = Number(request.headers.get("content-length") ?? "0");
  if (value > maximum) return Promise.reject(new Error("request_too_large"));
  return Promise.resolve();
}

export function getDeviceCredential(request: Request): string {
  const credential = request.headers.get("x-phonebond-device-token");
  if (!credential || !/^[-A-Za-z0-9_.]{32,256}$/.test(credential)) {
    throw new Error("device_auth_required");
  }
  return credential;
}

export async function authenticateDevice(
  supabase: { from: (table: string) => any },
  credential: string
) {
  const digest = await sha256Hex(credential);
  const digestBytes = hexToBytes(digest);
  const { data, error } = await supabase
    .from("devices")
    .select("id,user_id,name,key_version,revoked_at")
    .eq("credential_hash", toPostgresBytea(digestBytes))
    .is("revoked_at", null)
    .limit(1)
    .maybeSingle();
  if (error || !data) throw new Error("invalid_device");
  return data;
}

export async function enforceDeviceRateLimit(
  supabase: { rpc: (name: string, args: Record<string, unknown>) => Promise<{ data: unknown; error: unknown }> },
  deviceId: string,
  operation: string,
  limit: number,
  windowSeconds = 60,
): Promise<void> {
  const { data, error } = await supabase.rpc("consume_device_rate_limit", {
    p_device_id: deviceId,
    p_operation: operation,
    p_limit: limit,
    p_window_seconds: windowSeconds,
  });
  if (error) throw new Error("rate_limit_unavailable");
  if (data !== true) throw new Error("rate_limited");
}

export function hexToBytes(hex: string): Uint8Array {
  if (!/^[0-9a-f]{64}$/.test(hex)) throw new Error("invalid_hash");
  const bytes = new Uint8Array(32);
  for (let index = 0; index < 32; index++) {
    bytes[index] = Number.parseInt(hex.slice(index * 2, index * 2 + 2), 16);
  }
  return bytes;
}
