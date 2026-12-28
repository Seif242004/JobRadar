/** "Layla Mansour - Acme.pdf": letters a file system accepts, ending in .pdf. */
export const cvFileName = (...parts: (string | null | undefined)[]) => `${cvBaseName(...parts)}.pdf`;

/** The same name without an ending, for the other kinds of file. */
export function cvBaseName(...parts: (string | null | undefined)[]): string {
  const base = parts
    .map((p) => (p ?? '').trim())
    .filter(Boolean)
    .join(' - ')
    .replace(/[\\/:*?"<>|\p{Cc}]+/gu, ' ')
    .replace(/\s+/g, ' ')
    .trim()
    .slice(0, 90);
  return base || 'CV';
}
