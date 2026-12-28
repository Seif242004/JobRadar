import { glyphsOf, widthOf, type Face, type Faces } from './fonts';
import type { Flow, FlowLine } from './model';

/**
 * Writes a CV as a PDF with real text: every word at its place, in an embedded font, with links that work.
 * Small on purpose: text, thin lines and links are all a CV needs, and it runs in the browser, so the CV
 * never leaves the device.
 */

export interface PlacedLine {
  line: FlowLine;
  y: number;
}

/** Room under the last baseline that a page break leaves for the next heading's first line. */
const KEEP = 2;

/** Cuts the lines into pages. A CV that fitted one page stays on it when a slightly tighter spacing allows. */
export function paginate(flow: Flow): PlacedLine[][] {
  const total = flow.lines.reduce((s, l) => s + l.gap, 0);
  const first = flow.lines[0]?.gap ?? 0;
  const over = total - flow.bottom;
  // Up to 6% tighter is not seen; beyond that the text goes on to a second page.
  const squeeze =
    flow.pages === 1 && over > 0 && over < (total - first) * 0.06 ? 1 - over / (total - first) : 1;
  const pages: PlacedLine[][] = [];
  let page: PlacedLine[] = [];
  let y = 0;
  flow.lines.forEach((line, i) => {
    const gap = i === 0 ? line.gap : line.gap * squeeze;
    const heading = line.rules.length > 0;
    // At the page's own spacing: counted at the full one, the last heading of a tightened page went to the next.
    const need = heading ? flow.lines.slice(i + 1, i + 1 + KEEP).reduce((s, l) => s + l.gap, 0) * squeeze : 0;
    if (page.length > 0 && y + gap + need > flow.bottom + 0.5) {
      pages.push(page);
      page = [];
      y = 0;
    }
    y = page.length === 0 ? (pages.length === 0 ? gap : Math.min(first, 60)) : y + gap;
    page.push({ line, y });
  });
  if (page.length > 0) pages.push(page);
  return pages;
}

const n = (v: number) => (Math.round(v * 1000) / 1000).toString();
const hex4 = (v: number) => v.toString(16).padStart(4, '0').toUpperCase();
const rgb = (c: string) => [1, 3, 5].map((i) => n(parseInt(c.slice(i, i + 2), 16) / 255)).join(' ');

/** Text for the document's properties, in the one encoding that takes every letter. */
const utf16 = (s: string) =>
  `<FEFF${Array.from({ length: s.length }, (_, i) => hex4(s.charCodeAt(i))).join('')}>`;
const uri = (s: string) => `(${encodeURI(decodeSafe(s)).replace(/[\\()]/g, (c) => `\\${c}`)})`;
function decodeSafe(s: string) {
  try {
    return decodeURI(s);
  } catch {
    return s;
  }
}

async function deflate(data: Uint8Array): Promise<Uint8Array | null> {
  if (typeof CompressionStream === 'undefined') return null;
  const packer = new CompressionStream('deflate');
  const writer = packer.writable.getWriter();
  void writer.write(data as BufferSource).then(() => writer.close());
  const parts: Uint8Array[] = [];
  const reader = packer.readable.getReader();
  for (let r = await reader.read(); !r.done; r = await reader.read()) parts.push(r.value);
  return concat(parts);
}

export async function writePdf(
  flow: Flow,
  faces: Faces,
  about: { title: string; author?: string },
): Promise<Uint8Array> {
  const encoder = new TextEncoder();
  const objects: (Uint8Array | null)[] = [];
  const reserve = () => objects.push(null);
  const set = (id: number, body: string | Uint8Array) => {
    objects[id - 1] = typeof body === 'string' ? encoder.encode(body) : body;
  };
  const stream = async (id: number, data: Uint8Array, extra = '') => {
    const packed = await deflate(data);
    const body = packed ?? data;
    const filter = packed ? '/Filter/FlateDecode' : '';
    set(
      id,
      concat([
        encoder.encode(`<<${extra}${filter}/Length ${body.length}>>stream\n`),
        body,
        encoder.encode('\nendstream'),
      ]),
    );
  };

  const catalog = reserve();
  const tree = reserve();
  const info = reserve();
  const used = new Map<Face, { id: number; label: string; glyphs: Map<number, string> }>();
  const fontFor = (face: Face) => {
    let u = used.get(face);
    if (!u) {
      u = { id: reserve(), label: `F${used.size + 1}`, glyphs: new Map() };
      used.set(face, u);
    }
    return u;
  };

  const kids: number[] = [];
  const contents: { id: number; page: number; body: string; notes: number[] }[] = [];
  for (const placed of paginate(flow)) {
    const page = reserve();
    const content = reserve();
    kids.push(page);
    const notes: number[] = [];
    const body: string[] = [];
    for (const { line, y } of placed) {
      const base = flow.pageHeight - y;
      for (const r of line.rules)
        body.push(
          `${rgb(r.color)} rg ${n(r.x)} ${n(base - r.dy - r.thickness / 2)} ${n(r.width)} ${n(r.thickness)} re f`,
        );
      line.atoms.forEach((a, i) => {
        const { face, ids, chars } = glyphsOf(faces, a.style, a.text);
        const font = fontFor(face);
        ids.forEach((g, k) => font.glyphs.set(g, chars[k] ?? ''));
        const natural = widthOf(faces, a.style, a.text);
        // Fills the room the word had in the file, so its neighbours stay where they were.
        const stretch = natural > 0 ? Math.min(1.25, Math.max(0.8, a.width / natural)) : 1;
        const next = line.atoms[i + 1];
        const space = next && !next.glued ? face.glyph(32) : 0;
        if (space) font.glyphs.set(space, ' ');
        const codes = [...ids, ...(space ? [space] : [])].map(hex4).join('');
        body.push(
          `BT ${rgb(a.style.color)} rg /${font.label} ${n(a.style.size)} Tf ${n(stretch * 100)} Tz ` +
            `1 0 0 1 ${n(a.x)} ${n(base - a.dy)} Tm <${codes}> Tj ET`,
        );
        if (a.url) {
          const from = line.atoms[i - 1];
          // One link for the whole run of words, not one for each.
          if (from?.url === a.url) return;
          let end = a.x + a.width;
          for (let k = i + 1; line.atoms[k]?.url === a.url; k++) {
            const w = line.atoms[k];
            if (w) end = w.x + w.width;
          }
          const id = reserve();
          const low = base - a.style.size * 0.25;
          set(
            id,
            `<</Type/Annot/Subtype/Link/Border[0 0 0]/Rect[${n(a.x)} ${n(low)} ${n(end)} ${n(low + a.style.size * 1.15)}]/A<</S/URI/URI${uri(a.url)}>>>>`,
          );
          notes.push(id);
        }
      });
    }
    contents.push({ id: content, page, body: body.join('\n'), notes });
  }
  const resources = `<</Font<<${[...used.values()].map((u) => `/${u.label} ${u.id} 0 R`).join('')}>>>>`;
  for (const c of contents) {
    await stream(c.id, encoder.encode(c.body));
    set(
      c.page,
      `<</Type/Page/Parent ${tree} 0 R/MediaBox[0 0 ${n(flow.pageWidth)} ${n(flow.pageHeight)}]/Resources ${resources}/Contents ${c.id} 0 R` +
        `${c.notes.length ? `/Annots[${c.notes.map((i) => `${i} 0 R`).join(' ')}]` : ''}>>`,
    );
  }
  for (const [face, u] of used) {
    const file = reserve();
    const descriptor = reserve();
    const child = reserve();
    const unicode = reserve();
    await stream(file, face.bytes, `/Length1 ${face.bytes.length}`);
    set(
      descriptor,
      `<</Type/FontDescriptor/FontName/${face.name}/Flags 4/FontBBox[${face.bbox.join(' ')}]/ItalicAngle ${face.italicAngle}` +
        `/Ascent ${n(face.ascent)}/Descent ${n(face.descent)}/CapHeight ${n(face.capHeight)}/StemV 80/FontFile2 ${file} 0 R>>`,
    );
    const ids = [...u.glyphs.keys()].sort((a, b) => a - b);
    set(
      child,
      `<</Type/Font/Subtype/CIDFontType2/BaseFont/${face.name}/CIDSystemInfo<</Registry(Adobe)/Ordering(Identity)/Supplement 0>>` +
        `/FontDescriptor ${descriptor} 0 R/DW 500/CIDToGIDMap/Identity/W[${ids.map((g) => `${g}[${n(face.advance(g))}]`).join('')}]>>`,
    );
    const pairs = ids.map((g) => {
      const text = u.glyphs.get(g) ?? '';
      return `<${hex4(g)}><${Array.from({ length: text.length }, (_, i) => hex4(text.charCodeAt(i))).join('')}>`;
    });
    const blocks: string[] = [];
    for (let i = 0; i < pairs.length; i += 100) {
      const some = pairs.slice(i, i + 100);
      blocks.push(`${some.length} beginbfchar\n${some.join('\n')}\nendbfchar`);
    }
    await stream(
      unicode,
      encoder.encode(
        `/CIDInit /ProcSet findresource begin 12 dict begin begincmap /CIDSystemInfo<</Registry(Adobe)/Ordering(UCS)/Supplement 0>> def ` +
          `/CMapName/Adobe-Identity-UCS def /CMapType 2 def 1 begincodespacerange <0000><FFFF> endcodespacerange\n` +
          `${blocks.join('\n')}\nendcmap CMapName currentdict /CMap defineresource pop end end`,
      ),
    );
    set(
      u.id,
      `<</Type/Font/Subtype/Type0/BaseFont/${face.name}/Encoding/Identity-H/DescendantFonts[${child} 0 R]/ToUnicode ${unicode} 0 R>>`,
    );
  }
  set(catalog, `<</Type/Catalog/Pages ${tree} 0 R/Lang(en)/ViewerPreferences<</DisplayDocTitle true>>>>`);
  set(tree, `<</Type/Pages/Count ${kids.length}/Kids[${kids.map((k) => `${k} 0 R`).join(' ')}]>>`);
  set(info, `<</Title${utf16(about.title)}${about.author ? `/Author${utf16(about.author)}` : ''}>>`);

  const parts: Uint8Array[] = [encoder.encode('%PDF-1.7\n%\u00e2\u00e3\u00cf\u00d3\n')];
  let at = parts[0]?.length ?? 0;
  const offsets: number[] = [];
  objects.forEach((body, i) => {
    offsets.push(at);
    const whole = concat([
      encoder.encode(`${i + 1} 0 obj\n`),
      body ?? encoder.encode('null'),
      encoder.encode('\nendobj\n'),
    ]);
    parts.push(whole);
    at += whole.length;
  });
  parts.push(
    encoder.encode(
      `xref\n0 ${objects.length + 1}\n0000000000 65535 f \n${offsets.map((o) => `${String(o).padStart(10, '0')} 00000 n \n`).join('')}` +
        `trailer\n<</Size ${objects.length + 1}/Root ${catalog} 0 R/Info ${info} 0 R>>\nstartxref\n${at}\n%%EOF\n`,
    ),
  );
  return concat(parts);
}

function concat(parts: Uint8Array[]): Uint8Array {
  const out = new Uint8Array(parts.reduce((s, p) => s + p.length, 0));
  let at = 0;
  for (const p of parts) {
    out.set(p, at);
    at += p.length;
  }
  return out;
}
