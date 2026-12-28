/** Reads the parts of a Word file, which is a zip of XML. Only what a CV needs: no zip64, no passwords. */

const MOST = 20 * 1024 * 1024;

async function inflate(data: Uint8Array): Promise<Uint8Array> {
  const unpacker = new DecompressionStream('deflate-raw');
  const writer = unpacker.writable.getWriter();
  writer
    .write(data as BufferSource)
    .then(() => writer.close())
    .catch(() => undefined);
  const parts: Uint8Array[] = [];
  let size = 0;
  const reader = unpacker.readable.getReader();
  for (let r = await reader.read(); !r.done; r = await reader.read()) {
    size += r.value.length;
    // A small file that unpacks without end is not a CV.
    if (size > MOST) throw new Error('part too large');
    parts.push(r.value);
  }
  const out = new Uint8Array(size);
  let at = 0;
  for (const p of parts) {
    out.set(p, at);
    at += p.length;
  }
  return out;
}

/** Opens a zip and returns a reader of its text parts; a part it does not have reads as null. */
export function openZip(bytes: ArrayBuffer): (name: string) => Promise<string | null> {
  const v = new DataView(bytes);
  const all = new Uint8Array(bytes);
  let end = bytes.byteLength - 22;
  while (end >= 0 && v.getUint32(end, true) !== 0x06054b50) end--;
  if (end < 0) throw new Error('not a zip');
  const decoder = new TextDecoder();
  const parts = new Map<string, { at: number; packed: number; method: number }>();
  let p = v.getUint32(end + 16, true);
  for (let i = 0; i < v.getUint16(end + 10, true) && v.getUint32(p, true) === 0x02014b50; i++) {
    const [name, extra, note] = [28, 30, 32].map((o) => v.getUint16(p + o, true)) as [number, number, number];
    parts.set(decoder.decode(all.subarray(p + 46, p + 46 + name)), {
      at: v.getUint32(p + 42, true),
      packed: v.getUint32(p + 20, true),
      method: v.getUint16(p + 10, true),
    });
    p += 46 + name + extra + note;
  }
  return async (name) => {
    const part = parts.get(name);
    if (!part) return null;
    const from = part.at + 30 + v.getUint16(part.at + 26, true) + v.getUint16(part.at + 28, true);
    const data = all.subarray(from, from + part.packed);
    return decoder.decode(part.method === 0 ? data : await inflate(data));
  };
}
