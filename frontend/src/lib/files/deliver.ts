/**
 * Hands a file to the person in the way their device can actually keep it.
 *
 * On iPhone and iPad a download link to bytes in memory often does nothing, above all when the site
 * runs from the Home Screen, and window.print() is ignored there. The share sheet works in both, and
 * it has "Save to Files", Mail and WhatsApp. Everywhere else a download link is the most reliable.
 */

/** What happened, so the caller can ask for a second tap when the browser wanted a fresh one. */
export type Delivery = 'shared' | 'saved' | 'cancelled' | 'needs-tap';

/** iPhone, iPod, or an iPad (which reports itself as a Mac with a touch screen). */
export function isAppleTouch(nav: Pick<Navigator, 'userAgent' | 'maxTouchPoints'> = navigator): boolean {
  if (/iP(hone|od|ad)/.test(nav.userAgent)) return true;
  return nav.userAgent.includes('Macintosh') && nav.maxTouchPoints > 1;
}

function errorName(error: unknown): string | null {
  return typeof error === 'object' && error !== null && 'name' in error ? String(error.name) : null;
}

/** Saves through a temporary link; the address is freed once the browser has had time to read it. */
export function saveWithLink(blob: Blob, filename: string) {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  a.rel = 'noopener';
  document.body.append(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 60_000);
}

/**
 * Shares the file on Apple touch devices and saves it everywhere else. Call it straight from a tap:
 * Safari only opens the share sheet inside the tap that asked for it, so fetch the bytes beforehand.
 * When Safari says the tap has passed, the answer is 'needs-tap' and the caller asks for one more.
 */
export async function deliverFile(blob: Blob, filename: string): Promise<Delivery> {
  if (isAppleTouch() && typeof navigator.share === 'function') {
    const file = new File([blob], filename, { type: blob.type || 'application/pdf' });
    if (typeof navigator.canShare === 'function' && navigator.canShare({ files: [file] })) {
      try {
        // Files only: iOS saves any title or text next to the file as a separate .txt in Save to Files.
        await navigator.share({ files: [file] });
        return 'shared';
      } catch (error) {
        const name = errorName(error);
        if (name === 'AbortError') return 'cancelled';
        if (name === 'NotAllowedError') return 'needs-tap';
        // Any other failure: the plain link below is still worth a try.
      }
    }
  }
  saveWithLink(blob, filename);
  return 'saved';
}
