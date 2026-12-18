/** One readable piece of a posting: a short heading, a paragraph, or a list of points. */
export type DescriptionBlock =
  { kind: 'heading'; text: string } | { kind: 'paragraph'; text: string } | { kind: 'list'; items: string[] };

const BULLET = /^\s*(?:[-*•·▪◦●–]|\d{1,2}[.)])\s+/;

/** A line that names a section ("Requirements:", "WHAT YOU WILL DO") rather than saying something. */
function isHeading(line: string): boolean {
  const s = line.trim();
  if (s.length < 3 || s.length > 60 || BULLET.test(s)) return false;
  if (s.endsWith(':') && s.split(/\s+/).length <= 7) return true;
  const letters = s.replace(/[^A-Za-z]/g, '');
  return letters.length >= 4 && letters === letters.toUpperCase() && s.split(/\s+/).length <= 6;
}

/**
 * Splits posting text into headings, paragraphs and lists, so a wall of text reads like the page it
 * came from. Nothing is reworded: lines keep their words, only bullet marks and heading colons go.
 */
export function parseDescription(text: string): DescriptionBlock[] {
  const blocks: DescriptionBlock[] = [];
  let paragraph: string[] = [];
  const flush = () => {
    if (paragraph.length) blocks.push({ kind: 'paragraph', text: paragraph.join(' ') });
    paragraph = [];
  };
  for (const raw of text.replace(/\r/g, '').split('\n')) {
    const line = raw.trim();
    if (!line) {
      flush();
      continue;
    }
    if (BULLET.test(line)) {
      flush();
      const item = line.replace(BULLET, '').trim();
      const last = blocks[blocks.length - 1];
      if (last?.kind === 'list') last.items.push(item);
      else blocks.push({ kind: 'list', items: [item] });
    } else if (isHeading(line)) {
      flush();
      blocks.push({ kind: 'heading', text: line.replace(/:$/, '') });
    } else {
      paragraph.push(line);
    }
  }
  flush();
  return blocks;
}
