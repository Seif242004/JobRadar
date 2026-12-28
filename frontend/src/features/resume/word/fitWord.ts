import type { Resume } from '../model';
import { layWord } from './wordToPdf';
import { WORD_SETTINGS, wordOf } from './writeWord';

type Fetch = Parameters<typeof layWord>[1];

/** Word breaks a line here and there differently from this layout, so a line and a half stays free. */
const SPARE = 18;

/**
 * The CV as a Word file on one page: set as roomily as one page allows, down to 8.5 pt type. When even that
 * is too long, `fits` is false and the file is the roomiest one, on as many pages as it needs.
 */
export async function fitWord(
  resume: Resume,
  get?: Fetch,
): Promise<{ bytes: Uint8Array<ArrayBuffer>; fits: boolean }> {
  for (const set of WORD_SETTINGS) {
    const bytes = wordOf(resume, undefined, set);
    const { end, limit } = await layWord(bytes.buffer, get);
    if (end <= limit - SPARE) return { bytes, fits: true };
  }
  return { bytes: wordOf(resume), fits: false };
}
