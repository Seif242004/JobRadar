import { useEffect, useRef, useState } from 'react';
import { resume as resumeText } from '@/i18n/resume';
import { linkBoxes } from './pdfText';
import type { OriginalFile } from './originalFile';

const t = resumeText.original;

interface PageView {
  width: number;
  height: number;
  links: { url: string; left: number; top: number; width: number; height: number }[];
}

/**
 * The uploaded PDF drawn page by page, exactly as the file has it, with its hyperlinks clickable
 * on top. pdf.js loads only when a CV from a file is shown.
 */
export function OriginalPdf({ file }: { file: OriginalFile }) {
  return <PdfPages bytes={file.bytes} label={t.label} />;
}

/** Any PDF drawn page by page (the uploaded CV, a tailored CV), links clickable on top. */
export function PdfPages({ bytes, label }: { bytes: ArrayBuffer; label: string }) {
  const box = useRef<HTMLDivElement>(null);
  const [pages, setPages] = useState<PageView[]>([]);
  const [failed, setFailed] = useState(false);
  const canvases = useRef<(HTMLCanvasElement | null)[]>([]);
  const [width, setWidth] = useState(0);

  useEffect(() => {
    const el = box.current;
    if (!el) return;
    const ro = new ResizeObserver(([entry]) => {
      const w = Math.round(entry?.contentRect.width ?? 0);
      // Redraw only for a real change in width, not for every pixel of a resize.
      setWidth((prev) => (Math.abs(prev - w) > 24 ? w : prev));
    });
    ro.observe(el);
    return () => ro.disconnect();
  }, []);

  useEffect(() => {
    if (!width) return;
    const live = { cancelled: false };
    const stopped = () => live.cancelled;
    let destroy: (() => void) | undefined;
    void (async () => {
      try {
        const [pdfjs, worker] = await Promise.all([
          import('pdfjs-dist'),
          import('pdfjs-dist/build/pdf.worker.min.mjs?url'),
        ]);
        pdfjs.GlobalWorkerOptions.workerSrc = worker.default;
        const task = pdfjs.getDocument({ data: bytes.slice(0) });
        destroy = () => void task.destroy();
        const doc = await task.promise;
        const views: PageView[] = [];
        const renders: { page: Awaited<ReturnType<typeof doc.getPage>>; scale: number }[] = [];
        for (let n = 1; n <= Math.min(doc.numPages, 6); n++) {
          const page = await doc.getPage(n);
          const base = page.getViewport({ scale: 1 });
          const scale = width / base.width;
          const vp = page.getViewport({ scale });
          const links = linkBoxes(await page.getAnnotations()).map((l) => {
            const [ax = 0, ay = 0, bx = 0, by = 0] = l.rect;
            const [x1 = 0, y1 = 0] = vp.convertToViewportPoint(ax, ay) as number[];
            const [x2 = 0, y2 = 0] = vp.convertToViewportPoint(bx, by) as number[];
            return {
              url: l.url,
              left: Math.min(x1, x2),
              top: Math.min(y1, y2),
              width: Math.abs(x2 - x1),
              height: Math.abs(y2 - y1),
            };
          });
          views.push({ width: vp.width, height: vp.height, links });
          renders.push({ page, scale });
        }
        if (live.cancelled) return;
        setPages(views);
        // Draw once the canvases exist, sharp on high-density screens.
        await new Promise((r) => requestAnimationFrame(r));
        const dpr = Math.min(window.devicePixelRatio || 1, 3);
        for (const [i, { page, scale }] of renders.entries()) {
          const canvas = canvases.current[i];
          if (!canvas || stopped()) continue;
          const vp = page.getViewport({ scale: scale * dpr });
          canvas.width = Math.floor(vp.width);
          canvas.height = Math.floor(vp.height);
          await page.render({ canvas, viewport: vp }).promise;
        }
      } catch {
        if (!stopped()) setFailed(true);
      }
    })();
    return () => {
      live.cancelled = true;
      destroy?.();
    };
  }, [bytes, width]);

  return (
    <div ref={box} className="flex flex-col gap-3" aria-label={label} role="document">
      {failed && <p className="text-sm text-ink-3">{t.failed}</p>}
      {pages.map((p, i) => (
        <div
          key={i}
          className="relative overflow-hidden rounded-sm border border-line bg-white shadow-[0_1px_3px_rgba(0,0,0,0.06)]"
          style={{ aspectRatio: `${p.width} / ${p.height}` }}
        >
          <canvas
            ref={(el) => {
              canvases.current[i] = el;
            }}
            className="block h-full w-full"
            aria-label={`${t.page} ${i + 1}`}
          />
          {p.links.map((l, j) => (
            <a
              key={j}
              href={l.url}
              target="_blank"
              rel="noopener noreferrer"
              title={l.url}
              aria-label={l.url}
              className="absolute rounded-xs focus-visible:outline-2 focus-visible:outline-accent"
              style={{
                left: `${(l.left / p.width) * 100}%`,
                top: `${(l.top / p.height) * 100}%`,
                width: `${(l.width / p.width) * 100}%`,
                height: `${(l.height / p.height) * 100}%`,
              }}
            />
          ))}
        </div>
      ))}
      {!failed && pages.length === 0 && (
        <div className="aspect-[8.5/11] animate-pulse rounded-sm border border-line bg-raised" />
      )}
    </div>
  );
}
