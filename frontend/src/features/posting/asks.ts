/**
 * Things a posting asks for that decide whether someone can take the job at all, and that are easy to miss far
 * down its text: a language besides English, shifts, military service, a licence. Read from its own words.
 */

const LANGUAGES =
  'German|French|Italian|Spanish|Turkish|Dutch|Portuguese|Russian|Chinese|Mandarin|Japanese|Korean|Polish|Greek|Hebrew|Swedish|Danish|Norwegian|Czech';
/** A language counts only beside a word that asks for it: "our German parent company" does not. */
const SPOKEN = new RegExp(
  `\\b(${LANGUAGES})\\b(?:[\\s-]+(?:language|speaker|speaking|skills?|proficiency|fluency)|\\s*(?:\\(|:|,|–|-|at|level)*\\s*\\b(?:[ABC][12]|native|fluent)\\b)` +
    `|\\b(?:fluen(?:t|cy)|proficien(?:t|cy)|native|command|knowledge|speak(?:s|ing)?|excellent|(?:very )?good|[ABC][12])(?:\\s+(?:in|of|level|or|and|written|spoken|both|the|English|Arabic|,))*\\s*,?\\s*(${LANGUAGES})\\b(?!\\s+(?:company|market|client|customer|team|office|law|tax))`,
  'gi',
);
const PLUS =
  /\b(?:is|are|as|would be|considered)?\s*(?:an?\s+)?(?:big\s+|strong\s+)?(?:plus|bonus|advantage|asset|preferred|nice to have|desirable)\b/i;
const LEVEL = /\b([ABC][12])\b/;

const lineAround = (text: string, at: number, length: number) => {
  const from = Math.max(text.lastIndexOf('\n', at), text.lastIndexOf('. ', at)) + 1;
  const ends = ['\n', '. ', ';'].map((s) => text.indexOf(s, at + length)).filter((i) => i >= 0);
  return text.slice(from, ends.length ? Math.min(...ends) : undefined);
};

/** "German C1", or "German (a plus)" where the posting only likes to see it. */
export function languagesAsked(text: string | null | undefined): string[] {
  const own = text ?? '';
  const found = new Map<string, string>();
  for (const m of own.matchAll(SPOKEN)) {
    const name = m[1] ?? m[2] ?? '';
    const key = name.charAt(0).toUpperCase() + name.slice(1).toLowerCase();
    if (!name || found.has(key)) continue;
    const line = lineAround(own, m.index, m[0].length);
    const level = LEVEL.exec(m[0])?.[1];
    found.set(key, PLUS.test(line) ? `${key} (a plus)` : level ? `${key} ${level}` : key);
  }
  return [...found.values()];
}

export type Shift = 'rotating' | 'night';
export function shiftsAsked(text: string | null | undefined): Shift | null {
  const own = text ?? '';
  if (/\bno (?:night|rotat\w+) shifts?\b/i.test(own)) return null;
  if (
    /\b(?:rotat(?:ing|ional)|24\s?\/\s?7|different|three|3)\s+(?:rotating\s+)?shifts?\b|\bshifts?\s+(?:rotat\w+|basis)\b/i.test(
      own,
    )
  )
    return 'rotating';
  return /\b(?:night|overnight|graveyard)\s+shifts?\b/i.test(own) ? 'night' : null;
}

export const militaryAsked = (text: string | null | undefined) =>
  /\bmilitary\s+(?:service|status)\b|\b(?:exempted|completed|finished|postponed)\b[^.\n]{0,40}\bmilitary\b/i.test(
    text ?? '',
  );

export const licenceAsked = (text: string | null | undefined) =>
  /\b(?:valid\s+)?driv(?:ing|er'?s?|ers)\s+licen[cs]e\b|\bown(?:s|ing)?\s+a\s+(?:car|vehicle)\b/i.test(
    text ?? '',
  );
