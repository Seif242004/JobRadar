import { HttpResponse, delay } from 'msw';
import { mockConfig } from './config';
import { userIdForAccess } from './db';

export const api = (path: string) => `/api${path}`;

export function problem(status: number, code: string, title: string, detail?: string) {
  return HttpResponse.json(
    { type: `https://jobradar.dev/problems/${code}`, title, status, detail: detail ?? title },
    { status, headers: { 'Content-Type': 'application/problem+json' } },
  );
}

export async function latency() {
  if (mockConfig.latencyMs > 0) await delay(mockConfig.latencyMs);
}

/** Resolves the signed-in user from the Bearer token, or null (the caller answers 401). */
export function currentUser(request: Request): string | null {
  const header = request.headers.get('Authorization');
  const token = header?.startsWith('Bearer ') ? header.slice(7) : null;
  return userIdForAccess(token);
}

export const unauthorized = () => problem(401, 'unauthorized', 'Sign in to continue.');

/** Slices a list into a cursor page; the cursor is the next offset. */
export function page<T>(items: T[], url: URL, defaultLimit = 20) {
  const limit = Math.max(1, Math.min(100, Number(url.searchParams.get('limit') ?? defaultLimit)));
  const offset = Number(url.searchParams.get('cursor') ?? 0) || 0;
  const slice = items.slice(offset, offset + limit);
  const next = offset + limit < items.length ? String(offset + limit) : null;
  return { items: slice, nextCursor: next };
}

export function sseFrame(event: string, data: unknown): string {
  return `event: ${event}\ndata: ${JSON.stringify(data)}\n\n`;
}

export function sleep(ms: number, signal: AbortSignal): Promise<void> {
  return new Promise((resolve, reject) => {
    if (signal.aborted) {
      reject(new DOMException('Aborted', 'AbortError'));
      return;
    }
    if (ms <= 0) {
      resolve();
      return;
    }
    const t = setTimeout(resolve, ms);
    signal.addEventListener(
      'abort',
      () => {
        clearTimeout(t);
        reject(new DOMException('Aborted', 'AbortError'));
      },
      { once: true },
    );
  });
}

export const SSE_HEADERS = {
  'Content-Type': 'text/event-stream',
  'Cache-Control': 'no-cache',
  Connection: 'keep-alive',
};
