import type { TextStyle } from './model';

/**
 * The open fonts a CV is drawn with. A CV's own font usually cannot be used again (the file holds only the
 * letters it needed), so each common one has a stand-in, where possible with exactly the same widths:
 * Carlito for Calibri, Liberation for Arial and Times New Roman, Caladea for Cambria, Gelasio for Georgia.
 * scripts/make-cv-fonts.py makes the files.
 */

const FILES = import.meta.glob<string>('./fonts/*.ttf', { query: '?url', import: 'default', eager: true });

export type FamilyId =
  | 'carlito'
  | 'caladea'
  | 'sans'
  | 'serif'
  | 'gelasio'
  | 'garamond'
  | 'lato'
  | 'roboto'
  | 'opensans'
  | 'montserrat'
  | 'poppins'
  | 'inter'
  | 'cmu'
  | 'symbols';

/** `same`: the stand-in has the widths (and nearly the shapes) of the font, or is that font. */
const FAMILIES: [RegExp, FamilyId, boolean][] = [
  [/calibri|carlito/i, 'carlito', true],
  [/cambria|caladea/i, 'caladea', true],
  [/georgia|gelasio/i, 'gelasio', true],
  [/garamond/i, 'garamond', false],
  [/lato/i, 'lato', true],
  [/roboto/i, 'roboto', true],
  [/open ?-?sans/i, 'opensans', true],
  [/montserrat/i, 'montserrat', true],
  [/poppins/i, 'poppins', true],
  [/\binter(?:\b|\d|_)/i, 'inter', true],
  [/sf ?pro|segoe|san ?francisco/i, 'inter', false],
  [/emoji|symbol|wingdings|dingbats|dejavu/i, 'symbols', true],
  [/\b(?:cm|sf)[a-z]{1,4}\d|\blm[a-z]+\d|cmu|latin ?modern|computer ?modern/i, 'cmu', true],
  [/arial|helvetica|liberation ?sans|arimo|nimbus ?sans|verdana|tahoma|trebuchet/i, 'sans', true],
  [/times|liberation ?serif|tinos|nimbus ?rom|termes/i, 'serif', true],
  [/book ?antiqua|palatino|century|baskerville|minion/i, 'garamond', false],
];

/** The family a font of the file is drawn in, and whether it is a true likeness. */
export function familyOf(style: Pick<TextStyle, 'font' | 'serif'>): { id: FamilyId; same: boolean } {
  for (const [name, id, same] of FAMILIES)
    if (name.test(style.font))
      return { id, same: same && !/verdana|tahoma|trebuchet|narrow|condensed/i.test(style.font) };
  return { id: style.serif ? 'serif' : 'sans', same: false };
}

export type FaceKey = `${FamilyId}-${'r' | 'b' | 'i' | 'bi'}`;
export const faceOf = (s: Pick<TextStyle, 'font' | 'serif' | 'bold' | 'italic'>): FaceKey =>
  familyOf(s).id === 'symbols'
    ? 'symbols-r'
    : `${familyOf(s).id}-${s.bold ? (s.italic ? 'bi' : 'b') : s.italic ? 'i' : 'r'}`;

/** The names programs know the fonts by: bold text is told apart by them, here and in hiring systems. */
const NAMES: Record<FamilyId, string> = {
  carlito: 'Carlito',
  caladea: 'Caladea',
  sans: 'LiberationSans',
  serif: 'LiberationSerif',
  gelasio: 'Gelasio',
  garamond: 'EBGaramond',
  lato: 'Lato',
  roboto: 'Roboto',
  opensans: 'OpenSans',
  montserrat: 'Montserrat',
  poppins: 'Poppins',
  inter: 'Inter',
  cmu: 'CMUSerif',
  symbols: 'DejaVuSans',
};
const nameOf = (key: FaceKey) => {
  const [family, style] = key.split('-') as [FamilyId, 'r' | 'b' | 'i' | 'bi'];
  return `${NAMES[family]}-${{ r: 'Regular', b: 'Bold', i: 'Italic', bi: 'BoldItalic' }[style]}`;
};

export interface Face {
  key: FaceKey;
  name: string;
  bytes: Uint8Array;
  unitsPerEm: number;
  ascent: number;
  descent: number;
  /** Room between lines that the font asks for, as Word gives it. */
  lineGap: number;
  capHeight: number;
  bbox: [number, number, number, number];
  italicAngle: number;
  glyph: (codePoint: number) => number;
  /** In thousandths of the size. */
  advance: (glyph: number) => number;
}

/** Reads what drawing text needs from a TrueType file: which glyph each letter is and how wide it is. */
export function readFace(key: FaceKey, bytes: Uint8Array): Face {
  const v = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const tables = new Map<string, number>();
  for (let i = 0; i < v.getUint16(4); i++) {
    const p = 12 + i * 16;
    tables.set(String.fromCharCode(...bytes.subarray(p, p + 4)), v.getUint32(p + 8));
  }
  const table = (tag: string) => {
    const at = tables.get(tag);
    if (at === undefined) throw new Error(`font ${key} has no ${tag}`);
    return at;
  };
  const head = table('head');
  const hhea = table('hhea');
  const hmtx = table('hmtx');
  const unitsPerEm = v.getUint16(head + 18);
  const metrics = v.getUint16(hhea + 34);
  const glyphs = characterMap(v, table('cmap'));
  const os2 = tables.get('OS/2');
  const per = 1000 / unitsPerEm;
  const cap = os2 !== undefined && v.getUint16(os2) >= 2 ? v.getInt16(os2 + 88) * per : 700;
  return {
    key,
    name: nameOf(key),
    bytes,
    unitsPerEm,
    ascent: v.getInt16(hhea + 4) * per,
    descent: v.getInt16(hhea + 6) * per,
    lineGap: v.getInt16(hhea + 8) * per,
    capHeight: cap || 700,
    bbox: [36, 38, 40, 42].map((o) => Math.round(v.getInt16(head + o) * per)) as Face['bbox'],
    italicAngle: key.endsWith('i') ? -12 : 0,
    glyph: (c) => glyphs.get(c) ?? 0,
    advance: (g) => v.getUint16(hmtx + Math.min(g, metrics - 1) * 4) * per,
  };
}

function characterMap(v: DataView, cmap: number): Map<number, number> {
  const out = new Map<number, number>();
  for (let i = 0; i < v.getUint16(cmap + 2); i++) {
    const t = cmap + v.getUint32(cmap + 4 + i * 8 + 4);
    if (v.getUint16(t) !== 4) continue;
    const n = v.getUint16(t + 6) / 2;
    for (let s = 0; s < n; s++) {
      const end = v.getUint16(t + 14 + s * 2);
      const start = v.getUint16(t + 16 + n * 2 + s * 2);
      const delta = v.getUint16(t + 16 + n * 4 + s * 2);
      const rangeAt = t + 16 + n * 6 + s * 2;
      const range = v.getUint16(rangeAt);
      for (let c = start; c <= end && c !== 0xffff; c++) {
        const g = range === 0 ? c : v.getUint16(rangeAt + range + (c - start) * 2);
        const id = g === 0 ? 0 : (g + delta) & 0xffff;
        if (id && !out.has(c)) out.set(c, id);
      }
    }
  }
  return out;
}

export type Faces = ReadonlyMap<FaceKey, Face>;
type Fetch = (url: string) => Promise<Uint8Array>;

const loaded = new Map<FaceKey, Promise<Face>>();
const overNetwork: Fetch = async (url) => {
  const res = await fetch(url);
  if (!res.ok) throw new Error(`font ${res.status}`);
  return new Uint8Array(await res.arrayBuffer());
};

/** Loads the faces these styles need, each once. */
export async function loadFaces(styles: Iterable<TextStyle>, get: Fetch = overNetwork): Promise<Faces> {
  const keys = new Set<FaceKey>(['sans-r', 'symbols-r']);
  for (const s of styles) keys.add(faceOf(s));
  const faces = await Promise.all(
    [...keys].map((key) => {
      let face = loaded.get(key);
      if (!face) {
        const url = FILES[`./fonts/${key}.ttf`];
        face = url ? get(url).then((b) => readFace(key, b)) : Promise.reject(new Error(`no font ${key}`));
        loaded.set(key, face);
        face.catch(() => loaded.delete(key));
      }
      return face;
    }),
  );
  return new Map(faces.map((f) => [f.key, f]));
}

/** Letters no font here has are drawn as their plain relatives. */
const PLAIN: Record<string, string> = {
  '●': '•',
  '◦': '•',
  '○': '•',
  '■': '▪',
  '➢': '•',
  '►': '•',
  '\u2011': '-',
  '✓': '•',
};

/** The face and glyphs a word is drawn with: letters its own font lacks come from the plain one. */
export function glyphsOf(
  faces: Faces,
  style: TextStyle,
  text: string,
): { face: Face; ids: number[]; chars: string[] } {
  const first = faces.get(faceOf(style));
  const own = first && first.key !== 'symbols-r' ? first : faces.get('sans-r');
  const plain = faces.get('sans-r');
  if (!own || !plain) throw new Error('fonts are not loaded');
  const chars = Array.from(text).map((c) => (own.glyph(c.codePointAt(0) ?? 0) ? c : (PLAIN[c] ?? c)));
  const has = (f: Face | undefined, cs: string[]): f is Face =>
    f !== undefined && cs.every((c) => f.glyph(c.codePointAt(0) ?? 0));
  const marks = faces.get('symbols-r');
  const raw = Array.from(text);
  // A star or tick the text fonts lack is drawn as it is, from the font of symbols.
  if (!has(own, raw) && has(marks, raw))
    return { face: marks, ids: raw.map((c) => marks.glyph(c.codePointAt(0) ?? 0)), chars: raw };
  const face = has(own, chars) || !has(plain, chars) ? own : plain;
  return { face, ids: chars.map((c) => face.glyph(c.codePointAt(0) ?? 0)), chars };
}

export function widthOf(faces: Faces, style: TextStyle, text: string): number {
  const { face, ids } = glyphsOf(faces, style, text);
  return (ids.reduce((s, g) => s + face.advance(g), 0) * style.size) / 1000;
}
