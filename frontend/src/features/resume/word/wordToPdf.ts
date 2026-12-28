import { loadFaces } from '../page/fonts';
import { writePdf } from '../page/writePdf';
import { layoutSheet } from './sheet';
import { openZip } from './zip';
import { WordPage } from './layoutWord';
import { stylesOfBlocks, WordReader } from './wordBlocks';
import { attr, kid, kids, WordStyles } from './wordStyles';

/**
 * A Word CV as a PDF, made on this device, so the rest of CV studio treats it like any other file. It
 * keeps the text, order, fonts, tabs, bullets, rules and links; pictures and coloured panels are left out.
 */
export async function wordToPdf(bytes: ArrayBuffer, title: string, get?: Fetch): Promise<Uint8Array> {
  const { page, end, faces } = await layWord(bytes, get);
  return writePdf(page.flow(end), faces, { title });
}

type Fetch = Parameters<typeof loadFaces>[1];

/** The Word file set on its page: where its text ends, and where the first page does. */
export async function layWord(bytes: ArrayBuffer, get?: Fetch) {
  const part = openZip(bytes);
  const xml = async (name: string) => {
    const text = await part(name);
    if (!text) return null;
    const doc = new DOMParser().parseFromString(text, 'application/xml');
    return doc.getElementsByTagName('parsererror').length > 0 ? null : doc;
  };
  const doc = await xml('word/document.xml');
  const body = kid(doc?.documentElement, 'body');
  if (!body) throw new Error('not a Word document');
  const [styles, numbering, theme, settings, app] = await Promise.all(
    [
      'word/styles.xml',
      'word/numbering.xml',
      'word/theme/theme1.xml',
      'word/settings.xml',
      'docProps/app.xml',
    ].map(xml),
  );
  const looks = new WordStyles(styles ?? null, numbering ?? null, theme ?? null);
  const targets = async (of: string) => {
    const rels = await xml(`word/_rels/${of}.rels`);
    return new Map(
      kids(rels?.documentElement, 'Relationship').map((r) => [attr(r, 'Id') ?? '', attr(r, 'Target') ?? '']),
    );
  };
  const links = await targets('document.xml');
  const sheet = layoutSheet(body, settings ?? null, app ?? null);
  const blocks = new WordReader(looks, links).blocks(body);

  // Names and contact details are often put in the page's header.
  const section = kid(body, 'sectPr');
  const heads = kids(section, 'headerReference');
  const wanted =
    (kid(section, 'titlePg') ? heads.find((h) => attr(h, 'type') === 'first') : undefined) ??
    heads.find((h) => attr(h, 'type') === 'default');
  const name = links.get(attr(wanted, 'id') ?? '');
  const head = name ? await xml(`word/${name}`) : null;
  const header = head && name ? new WordReader(looks, await targets(name)).blocks(head.documentElement) : [];

  const faces = await loadFaces(stylesOfBlocks([...header, ...blocks]), get);
  const page = new WordPage(faces, sheet);
  const right = sheet.width - sheet.right;
  const from = header.length > 0 ? page.blocks(header, sheet.left, right, sheet.header) : 0;
  const end = page.blocks(blocks, sheet.left, right, Math.max(sheet.top, from));
  return { page, end, faces, limit: sheet.height - sheet.bottom };
}
