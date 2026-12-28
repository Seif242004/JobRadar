/** A zip archive of small text files, uncompressed: all a Word file needs to be. */

const TABLE = Uint32Array.from({ length: 256 }, (_, n) => {
  let c = n;
  for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
  return c >>> 0;
});

export function crc32(bytes: Uint8Array): number {
  let c = 0xffffffff;
  for (const b of bytes) c = (TABLE[(c ^ b) & 0xff] ?? 0) ^ (c >>> 8);
  return (c ^ 0xffffffff) >>> 0;
}

/** Midnight on 1 January 2000: the same CV always gives the same file. */
const DATE = (20 << 9) | (1 << 5) | 1;
const UTF8 = 0x0800;

export function zipFiles(files: Record<string, string>): Uint8Array<ArrayBuffer> {
  const encoder = new TextEncoder();
  const parts: Uint8Array[] = [];
  const index: Uint8Array[] = [];
  let at = 0;
  for (const [path, content] of Object.entries(files)) {
    const name = encoder.encode(path);
    const data = encoder.encode(content);
    // Everything from "version needed" to "extra length" is the same in both records.
    const shared = new Uint8Array(26);
    const v = new DataView(shared.buffer);
    v.setUint16(0, 20, true);
    v.setUint16(2, UTF8, true);
    v.setUint16(8, DATE, true);
    v.setUint32(10, crc32(data), true);
    v.setUint32(14, data.length, true);
    v.setUint32(18, data.length, true);
    v.setUint16(22, name.length, true);
    const local = join([Uint8Array.of(0x50, 0x4b, 3, 4), shared, name, data]);
    const offset = new Uint8Array(14);
    new DataView(offset.buffer).setUint32(10, at, true);
    index.push(join([Uint8Array.of(0x50, 0x4b, 1, 2, 20, 0), shared, offset, name]));
    parts.push(local);
    at += local.length;
  }
  const directory = join(index);
  const end = new Uint8Array(22);
  const v = new DataView(end.buffer);
  v.setUint32(0, 0x06054b50, true);
  v.setUint16(8, parts.length, true);
  v.setUint16(10, parts.length, true);
  v.setUint32(12, directory.length, true);
  v.setUint32(16, at, true);
  return join([...parts, directory, end]);
}

function join(chunks: Uint8Array[]): Uint8Array<ArrayBuffer> {
  const out = new Uint8Array(chunks.reduce((n, c) => n + c.length, 0));
  let at = 0;
  for (const c of chunks) {
    out.set(c, at);
    at += c.length;
  }
  return out;
}
