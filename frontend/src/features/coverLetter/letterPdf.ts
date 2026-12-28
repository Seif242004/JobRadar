import type { Resume } from '@/features/resume/model';
import { headerLines, plainLook, stylesOf } from '@/features/resume/page/compose';
import { setWords } from '@/features/resume/page/editFlow';
import { loadFaces } from '@/features/resume/page/fonts';
import type { Flow } from '@/features/resume/page/model';
import { writePdf } from '@/features/resume/page/writePdf';

const WIDTH = 595.28;
const HEIGHT = 841.89;
const MARGIN = 64;

/** The letter on an A4 page under the CV's own name and contact line, made on this device. */
export async function letterPdf(
  resume: Resume,
  text: string,
  get?: Parameters<typeof loadFaces>[1],
): Promise<Uint8Array> {
  const look = { ...plainLook(11, resume.design), centred: false };
  const faces = await loadFaces(stylesOf(look), get);
  const flow: Flow = {
    pageWidth: WIDTH,
    pageHeight: HEIGHT,
    left: MARGIN,
    right: WIDTH - MARGIN,
    bottom: HEIGHT - MARGIN,
    pages: 1,
    lines: [],
  };
  const set = { faces, flow };
  flow.lines = headerLines(set, look, resume, MARGIN + look.name.size * 0.4);
  const leading = look.body.size * 1.4;
  text.split('\n').reduce((gap, line) => {
    const words = line.split(/\s+/).filter(Boolean);
    // An empty line is half a line of room, so a letter reads as paragraphs.
    if (words.length === 0) return leading * 1.6;
    const at = { x: flow.left, hang: flow.left, right: flow.right };
    const set_ = setWords(
      words.map((w) => ({ text: w, style: look.body, glued: false, url: undefined })),
      set,
      at,
      { gap, rules: [] },
    );
    flow.lines.push(...set_.map((l, i) => (i === 0 ? l : { ...l, gap: leading })));
    return leading;
  }, leading * 2.4);
  return writePdf(flow, faces, { title: `${resume.name || 'Cover'} letter`, author: resume.name });
}
