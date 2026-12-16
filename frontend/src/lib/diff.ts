/**
 * Word-level diff for improvement suggestions. Tokens keep their whitespace so the joined
 * segments reproduce both texts exactly. An LCS table is fine here: bullets are short (< 60 words).
 */
export type DiffOp = 'same' | 'add' | 'del';
export interface DiffSegment {
  op: DiffOp;
  text: string;
}

export function tokenize(text: string): string[] {
  return text.match(/\s+|[^\s]+/g) ?? [];
}

export function diffWords(before: string, after: string): DiffSegment[] {
  const a = tokenize(before);
  const b = tokenize(after);
  const n = a.length;
  const m = b.length;
  // L(i, j) = length of the LCS of a[i..] and b[j..], stored row-major in a flat array.
  const w = m + 1;
  const lcs = new Array<number>((n + 1) * w).fill(0);
  const L = (i: number, j: number) => lcs[i * w + j] ?? 0;
  const at = (xs: string[], k: number) => xs[k] ?? '';
  for (let i = n - 1; i >= 0; i--) {
    for (let j = m - 1; j >= 0; j--) {
      lcs[i * w + j] = at(a, i) === at(b, j) ? L(i + 1, j + 1) + 1 : Math.max(L(i + 1, j), L(i, j + 1));
    }
  }
  const out: DiffSegment[] = [];
  const push = (op: DiffOp, text: string) => {
    const last = out[out.length - 1];
    if (last?.op === op) last.text += text;
    else out.push({ op, text });
  };
  let i = 0;
  let j = 0;
  while (i < n && j < m) {
    if (at(a, i) === at(b, j)) {
      push('same', at(a, i));
      i++;
      j++;
    } else if (L(i + 1, j) >= L(i, j + 1)) {
      push('del', at(a, i));
      i++;
    } else {
      push('add', at(b, j));
      j++;
    }
  }
  while (i < n) push('del', at(a, i++));
  while (j < m) push('add', at(b, j++));
  return out;
}

// A number with an optional unit; the unit must end the word so "10 services" reads as "10".
const NUMBER = /\d+(?:[.,]\d+)?(?:\s?(?:%|ms|x|k|m|s|h)(?![a-z]))?/gi;

/** Numbers in `after` that `before` does not contain: a suggestion must not invent metrics. */
export function newNumbers(before: string, after: string): string[] {
  const seen = new Set((before.match(NUMBER) ?? []).map((s) => s.trim().toLowerCase()));
  return [...new Set((after.match(NUMBER) ?? []).map((s) => s.trim()))].filter(
    (num) => !seen.has(num.toLowerCase()),
  );
}

/** Splits a text into parts, marking each occurrence of any of the flagged terms (case-insensitive). */
export function markTerms(text: string, terms: string[]): { text: string; flagged: boolean }[] {
  const clean = terms.map((t) => t.trim()).filter(Boolean);
  if (clean.length === 0) return [{ text, flagged: false }];
  const escaped = clean.map((t) => t.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'));
  const re = new RegExp(`(${escaped.join('|')})`, 'gi');
  return text
    .split(re)
    .filter((part) => part !== '')
    .map((part) => ({ text: part, flagged: clean.some((t) => t.toLowerCase() === part.toLowerCase()) }));
}
