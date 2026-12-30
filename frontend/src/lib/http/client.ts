import type { z } from 'zod';
import {
  ApiError,
  ContractError,
  ServerUnavailableError,
  SessionExpiredError,
  problemSchema,
} from './errors';
import { session, type Tokens } from './session';
import { ANSWER_LIMIT_MS, fetchAwake, pause } from './wake';

/**
 * The single HTTP client for the gateway. Every call:
 *  - sends the in-memory access token,
 *  - waits while a sleeping free-tier server starts (see wake.ts),
 *  - on a 401, refreshes the token pair once (concurrent 401s share one refresh) and retries once;
 *    only a refresh the server rejects ends the session, a server that does not answer keeps it,
 *  - turns non-2xx answers into ApiError with the RFC 9457 problem detail,
 *  - validates the JSON body with a zod schema so a contract drift fails loudly, not silently.
 */

/** The gateway's /api prefix; VITE_API_BASE_URL points a static build at a gateway on another host. */
const configuredBase = import.meta.env.VITE_API_BASE_URL?.trim().replace(/\/+$/, '') ?? '';
export const API_BASE: string = configuredBase.length > 0 ? configuredBase : '/api';

export interface RequestOptions<T> {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  body?: unknown;
  schema?: z.ZodType<T>;
  signal?: AbortSignal;
  headers?: Record<string, string>;
  /** Sent as Idempotency-Key so a retried approve/tailor is not applied twice. */
  idempotencyKey?: string;
  /** Public endpoints (login, register) must not try to refresh. */
  auth?: boolean;
}

type RefreshFn = () => Promise<Tokens>;

let refreshInFlight: Promise<boolean> | null = null;
let onSessionExpired: (() => void) | null = null;

/** Lets the app react (navigate to sign-in, clear caches) when a refresh fails. */
export function setSessionExpiredHandler(handler: (() => void) | null) {
  onSessionExpired = handler;
}

/** Answers to /auth/refresh that mean the refresh token itself is no good (unknown, expired, reused). */
const REJECTED_STATUSES = new Set([400, 401, 403]);

/** What the next refresh asks for beside its tokens; see refreshBringing. */
let alongside: { query: string; give: (answer: unknown) => void } | null = null;

async function defaultRefresh(): Promise<Tokens> {
  const extra = alongside;
  alongside = null;
  try {
    const { tokens, opening } = await askForTokens(extra?.query);
    extra?.give(opening);
    return tokens;
  } catch (error) {
    extra?.give(null);
    throw error;
  }
}

async function askForTokens(query?: string): Promise<{ tokens: Tokens; opening: unknown }> {
  const refreshToken = session.refreshToken;
  if (!refreshToken) throw new SessionExpiredError();
  let res: Response;
  try {
    res = await fetchAwake(`${API_BASE}/auth/refresh${query ? `?${query}` : ''}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
      body: JSON.stringify({ refreshToken }),
    });
  } catch {
    // Offline, DNS, or the host dropped the connection while waking: nothing was decided.
    throw new ServerUnavailableError();
  }
  if (REJECTED_STATUSES.has(res.status)) throw new SessionExpiredError();
  // A 5xx, a 429, or a server still starting after the wake limit: try again later, keep the session.
  if (!res.ok) throw new ServerUnavailableError(res.status);
  const json = (await res.json()) as Partial<Tokens> & { opening?: unknown };
  if (typeof json.accessToken !== 'string' || typeof json.refreshToken !== 'string') {
    throw new SessionExpiredError();
  }
  return {
    tokens: { accessToken: json.accessToken, refreshToken: json.refreshToken },
    opening: json.opening,
  };
}

/**
 * Runs the refresh under a lock shared by every tab of the site. Two tabs refreshing with the same
 * token at once would look like token theft to the server (it revokes the whole session), so the
 * second tab waits, then reads the token the first one stored and refreshes with that instead.
 */
function withRefreshLock<T>(fn: () => Promise<T>): Promise<T> {
  const locks = typeof navigator === 'undefined' ? undefined : navigator.locks;
  if (!locks?.request) return fn();
  // A tab the phone froze in the middle of its turn never gives it up; say so instead of waiting for good.
  const patience = new AbortController();
  const timer = setTimeout(() => {
    patience.abort(new ServerUnavailableError());
  }, ANSWER_LIMIT_MS);
  return locks
    .request('jobradar-refresh', { signal: patience.signal }, () => {
      clearTimeout(timer);
      return fn();
    })
    .finally(() => {
      clearTimeout(timer);
    }) as Promise<T>;
}

let refreshFn: RefreshFn = defaultRefresh;

/** Test seam. */
export function setRefreshFn(fn: RefreshFn | null) {
  refreshFn = fn ?? defaultRefresh;
}

/**
 * Refreshes the token pair. Concurrent callers share one in-flight refresh, because the
 * identity service rotates refresh tokens and treats a reused one as theft (it revokes the family).
 * Resolves false when the server rejected the refresh token (the session is cleared); rejects with
 * ServerUnavailableError when the server did not answer (the session is kept for the next try).
 */
export function refreshSession(): Promise<boolean> {
  refreshInFlight ??= withRefreshLock(() => refreshFn())
    .then((tokens) => {
      session.set(tokens);
      return true;
    })
    .catch((error: unknown) => {
      if (error instanceof ServerUnavailableError) throw error;
      session.clear();
      onSessionExpired?.();
      return false;
    })
    .finally(() => {
      refreshInFlight = null;
    });
  return refreshInFlight;
}

/**
 * Refreshes the session and asks, in the same request, for what the app opens with (`query` as for GET
 * /opening). Coming back otherwise means two requests in a row, each waiting its turn on a busy server.
 * Resolves undefined when the server knows no such thing, or when a refresh was already on its way, and null
 * when the refresh failed.
 */
export function refreshBringing(query: string): Promise<unknown> {
  if (refreshInFlight) return Promise.resolve(undefined);
  const answer = new Promise<unknown>((give) => {
    alongside = { query, give };
  });
  refreshSession().then(
    () => alongside?.give(undefined),
    () => alongside?.give(undefined),
  );
  return answer;
}

function buildInit(options: RequestOptions<unknown>, accept: string): RequestInit {
  const headers: Record<string, string> = { Accept: accept, ...options.headers };
  let body: BodyInit | undefined;
  if (options.body instanceof FormData) {
    body = options.body;
  } else if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json';
    body = JSON.stringify(options.body);
  }
  if (options.idempotencyKey) headers['Idempotency-Key'] = options.idempotencyKey;
  const auth = options.auth ?? true;
  if (auth && session.accessToken) headers.Authorization = `Bearer ${session.accessToken}`;
  return { method: options.method ?? 'GET', headers, body, signal: options.signal };
}

async function send(path: string, options: RequestOptions<unknown>, accept: string): Promise<Response> {
  const auth = options.auth ?? true;
  // Just after a reload only the refresh token is there; asking without an access token is a sure 401.
  if (auth && !session.accessToken && session.refreshToken && !(await refreshSession()))
    throw new SessionExpiredError();
  let res = await fetchAwake(`${API_BASE}${path}`, buildInit(options, accept));
  // Asked for too much at once (quick taps, a few tabs). The server did nothing, so ask again shortly.
  for (let tries = 0; res.status === 429 && auth && tries < 3; tries++) {
    await pause(1000 + tries * 1000, options.signal);
    res = await fetchAwake(`${API_BASE}${path}`, buildInit(options, accept));
  }
  if (res.status === 401 && auth) {
    const refreshed = await refreshSession();
    if (!refreshed) throw new SessionExpiredError();
    res = await fetchAwake(`${API_BASE}${path}`, buildInit(options, accept));
    if (res.status === 401) {
      session.clear();
      onSessionExpired?.();
      throw new SessionExpiredError();
    }
  }
  if (!res.ok) throw await toApiError(res);
  return res;
}

async function toApiError(res: Response): Promise<ApiError> {
  let problem = {};
  try {
    const parsed = problemSchema.safeParse(await res.json());
    if (parsed.success) problem = parsed.data;
  } catch {
    /* body was not JSON */
  }
  return new ApiError(res.status, { status: res.status, ...problem });
}

export async function request<T = void>(path: string, options: RequestOptions<T> = {}): Promise<T> {
  const res = await send(path, options, 'application/json');
  if (res.status === 204) return undefined as T;
  const text = await res.text();
  const data: unknown = text ? JSON.parse(text) : undefined;
  if (!options.schema) return data as T;
  const parsed = options.schema.safeParse(data);
  if (!parsed.success) {
    console.error(`[api] ${path} does not match its contract`, parsed.error.issues);
    throw new ContractError(path, parsed.error.issues);
  }
  return parsed.data;
}

/** Opens a text/event-stream response with the same auth and refresh rules as request(). */
export async function openStream(
  path: string,
  options: Omit<RequestOptions<unknown>, 'schema'> = {},
): Promise<ReadableStream<Uint8Array>> {
  const res = await send(path, options, 'text/event-stream');
  if (!res.body) throw new ApiError(res.status, { title: 'The server sent an empty stream.' });
  return res.body;
}

export function newIdempotencyKey(): string {
  return crypto.randomUUID();
}

/** Downloads a binary (e.g. a CV PDF) with the same auth rules; returns a Blob. A body makes it a POST. */
export async function requestBlob(
  path: string,
  options: Pick<RequestOptions<unknown>, 'signal' | 'body'> = {},
): Promise<Blob> {
  const init: RequestOptions<unknown> = options.body === undefined ? options : { ...options, method: 'POST' };
  const res = await send(path, init, 'application/pdf, application/octet-stream');
  return res.blob();
}
