/**
 * Tells whether a page is set in two columns, from where its texts start and end. Shared by the reader that
 * makes the CV's fields and the one that rates its layout, so both see the same page.
 */

/** One stretch of text without a wide gap in it. */
export interface Span {
  from: number;
  to: number;
}

const crosses = (s: Span, x: number) => s.from < x - 1 && s.to > x + 1;

/**
 * The empty strip between two columns, or null. Two signs: many lines have text on both sides of it, or
 * lines that stand only on its left alternate down the page with lines only on its right, as in a side column
 * with its own line spacing. Right-aligned dates always share a line with a title, so they show neither.
 */
export function gutterOf(rows: Span[][]): number | null {
  const all = rows.flat();
  if (rows.length < 8 || !all.length) return null;
  const minX = Math.min(...all.map((s) => s.from));
  const width = Math.max(...all.map((s) => s.to)) - minX;
  let best: { x: number; both: number } | null = null;
  let side: { x: number; crossing: number } | null = null;
  for (let x = minX + width * 0.2; x <= minX + width * 0.72; x += 4) {
    let crossing = 0;
    let both = 0;
    const alone: ('l' | 'r')[] = [];
    for (const row of rows) {
      const l = row.some((s) => s.to <= x);
      const r = row.some((s) => s.from >= x);
      if (row.some((s) => crosses(s, x))) crossing++;
      else if (l && r) both++;
      else if (l) alone.push('l');
      else if (r) alone.push('r');
    }
    if (crossing > rows.length * 0.08) continue;
    if (x <= minX + width * 0.6 && both >= rows.length * 0.3 && (!best || both > best.both))
      best = { x, both };
    const turns = alone.filter((s, i) => i > 0 && s !== alone[i - 1]).length;
    const fewer = Math.min(alone.filter((s) => s === 'l').length, alone.filter((s) => s === 'r').length);
    if (turns >= 6 && fewer >= 5 && (!side || crossing < side.crossing)) side = { x, crossing };
  }
  return best?.x ?? side?.x ?? null;
}
