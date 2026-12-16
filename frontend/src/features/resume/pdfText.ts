/**
 * Reads the text of a PDF in the browser, line by line, so a CV can be turned into the editor's
 * fields without uploading it anywhere. pdf.js loads only when someone picks a file.
 */
export async function pdfLines(file: File): Promise<string[]> {
  const [pdfjs, worker] = await Promise.all([
    import('pdfjs-dist'),
    import('pdfjs-dist/build/pdf.worker.min.mjs?url'),
  ]);
  pdfjs.GlobalWorkerOptions.workerSrc = worker.default;
  const task = pdfjs.getDocument({ data: await file.arrayBuffer() });
  const doc = await task.promise;
  const lines: string[] = [];
  try {
    for (let n = 1; n <= Math.min(doc.numPages, 4); n++) {
      const page = await doc.getPage(n);
      const content = await page.getTextContent();
      const items: TextItem[] = [];
      for (const item of content.items as unknown[]) if (isText(item)) items.push(item);
      lines.push(...toLines(items));
    }
  } finally {
    void task.destroy();
  }
  return lines;
}

export interface TextItem {
  str: string;
  transform: number[];
  width: number;
  height: number;
}

const isText = (item: unknown): item is TextItem =>
  typeof item === 'object' && item !== null && 'str' in item && 'transform' in item;

/**
 * Groups text runs into lines by their baseline, left to right. A gap wider than about two
 * characters becomes a tab, which is how right-aligned dates and places stay apart from the title.
 */
export function toLines(items: TextItem[]): string[] {
  const rows: { y: number; items: TextItem[] }[] = [];
  for (const item of items) {
    if (!item.str.trim() && item.width === 0) continue;
    const y = item.transform[5] ?? 0;
    const tolerance = Math.max(2, (item.height || 10) * 0.4);
    const row = rows.find((r) => Math.abs(r.y - y) <= tolerance);
    if (row) row.items.push(item);
    else rows.push({ y, items: [item] });
  }
  rows.sort((a, b) => b.y - a.y);
  return rows
    .map((row) => {
      const sorted = row.items.sort((a, b) => (a.transform[4] ?? 0) - (b.transform[4] ?? 0));
      let line = '';
      let prevEnd: number | null = null;
      for (const item of sorted) {
        const x = item.transform[4] ?? 0;
        const charWidth = item.str.length ? item.width / item.str.length : 5;
        if (prevEnd !== null) {
          const gap = x - prevEnd;
          if (gap > Math.max(12, charWidth * 2.5)) line += '\t';
          else if (gap > charWidth * 0.2 && !line.endsWith(' ') && !item.str.startsWith(' ')) line += ' ';
        }
        line += item.str;
        prevEnd = x + item.width;
      }
      return line.trim();
    })
    .filter(Boolean);
}
