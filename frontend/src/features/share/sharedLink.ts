import { UNREADABLE_HOSTS } from '@/api/ingestion';

/**
 * What a share sheet or a bookmarklet hands us. Android puts the link in `text` more often than in
 * `url` ("Senior Java Engineer at Acme https://www.linkedin.com/jobs/view/123"), so the first
 * http(s) link anywhere wins and the rest of the text becomes a title hint.
 */
export interface Shared {
  url: string;
  hint: string;
}

const LINK = /https?:\/\/[^\s<>"']+/i;

export function readShared(params: URLSearchParams): Shared {
  const fields = ['url', 'text', 'title'].map((k) => params.get(k)?.trim() ?? '');
  let url = '';
  for (const f of fields) {
    const m = LINK.exec(f);
    if (m) {
      url = m[0].replace(/[).,;]+$/, '');
      break;
    }
  }
  const hint = fields
    .map((f) => f.replace(LINK, '').trim())
    .filter(Boolean)
    .join(' ')
    .replace(/\s+/g, ' ')
    .slice(0, 300);
  return { url, hint };
}

/** The forbidding site's display name ("LinkedIn") when the link points at one, else null. */
export function unreadableSite(url: string): string | null {
  let host: string;
  try {
    host = new URL(url).hostname.toLowerCase();
  } catch {
    return null;
  }
  const match = UNREADABLE_HOSTS.find((h) => host === h || host.endsWith(`.${h}`));
  if (!match) return null;
  const names: Record<string, string> = {
    'linkedin.com': 'LinkedIn',
    'indeed.com': 'Indeed',
    'glassdoor.com': 'Glassdoor',
    'naukrigulf.com': 'Naukrigulf',
    'forasna.com': 'Forasna',
  };
  return names[match] ?? match;
}

export function isWebLink(value: string): boolean {
  try {
    const u = new URL(value);
    return u.protocol === 'https:' || u.protocol === 'http:';
  } catch {
    return false;
  }
}

/**
 * A bookmarklet that opens /share with the current page's address and title. It only reads
 * location.href and document.title, so it works on any site without touching the page.
 */
export function bookmarkletHref(shareUrl: string): string {
  if (!isWebLink(shareUrl)) throw new Error('The share address must be a web link');
  // The address goes into the bookmarklet percent-encoded, with the few characters that
  // encodeURIComponent keeps (! ' ( ) *) encoded too, so only [A-Za-z0-9-_.~%] reach the
  // generated code and nothing in the address can break out of the string literal.
  const safe = encodeURIComponent(shareUrl).replace(
    /[!'()*]/g,
    (c) => `%${c.charCodeAt(0).toString(16).toUpperCase()}`,
  );
  const code = `(function(){window.open(decodeURIComponent('${safe}')+'?url='+encodeURIComponent(location.href)+'&title='+encodeURIComponent(document.title),'_blank','noopener')})()`;
  return `javascript:${code}`;
}

/** "wuzzuf.net/jobs/p/1" copied without its https:// is still a link; anything else stays as typed. */
export function withScheme(value: string): string {
  if (/^[a-z][a-z0-9+.-]*:/i.test(value) || !/^[^\s/@]+\.[a-z]{2,}(?:[/?#:]\S*)?$/i.test(value)) return value;
  return `https://${value}`;
}
