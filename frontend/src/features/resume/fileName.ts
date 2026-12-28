/** "Layla Mansour - Acme.pdf": letters a file system accepts, ending in .pdf. */
export function cvFileName(...parts: (string | null | undefined)[]): string {
  const base = parts
    .map((p) => (p ?? '').trim())
    .filter(Boolean)
    .join(' - ')
    .replace(/[\\/:*?"<>|\p{Cc}]+/gu, ' ')
    .replace(/\s+/g, ' ')
    .trim()
    .slice(0, 90);
  return `${base || 'CV'}.pdf`;
}
