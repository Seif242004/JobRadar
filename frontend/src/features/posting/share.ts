import type { Posting } from '@/api/ingestion';

/** The job's own public page: a friend can open it without a JobRadar account. */
export function shareUrl(p: Pick<Posting, 'sourceUrl' | 'applyUrl'>): string | null {
  return [p.sourceUrl, p.applyUrl].find((u) => u && /^https?:\/\//.test(u)) ?? null;
}

/**
 * Hands the job to the phone's own share sheet (WhatsApp, Messages, mail), or copies the link where
 * there is none. Resolves to what happened, so the page can say so.
 */
export async function shareJob(
  p: Pick<Posting, 'title' | 'companyName' | 'sourceUrl' | 'applyUrl'>,
): Promise<'shared' | 'copied' | 'closed'> {
  const url = shareUrl(p);
  if (!url) return 'closed';
  const title = [p.title, p.companyName].filter(Boolean).join(', ');
  if (typeof navigator.share === 'function') {
    try {
      await navigator.share({ title, text: title, url });
      return 'shared';
    } catch (error) {
      // Closing the sheet is not a failure; anything else falls back to copying.
      if (error instanceof DOMException && error.name === 'AbortError') return 'closed';
    }
  }
  await navigator.clipboard.writeText(`${title}\n${url}`);
  return 'copied';
}
