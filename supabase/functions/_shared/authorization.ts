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
    .eq("credential_hash", digestBytes)
    .is("revoked_at", null)
    .limit(1)
    .maybeSingle();
  if (error || !data) throw new Error("invalid_device");
  return data;
}

export function hexToBytes(hex: string): Uint8Array {
  if (!/^[0-9a-f]{64}$/.test(hex)) throw new Error("invalid_hash");
  const bytes = new Uint8Array(32);
  for (let index = 0; index < 32; index++) {
    bytes[index] = Number.parseInt(hex.slice(index * 2, index * 2 + 2), 16);
  }
  return bytes;
}
