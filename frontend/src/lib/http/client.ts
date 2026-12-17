import type { z } from 'zod';
import { ApiError, ContractError, SessionExpiredError, problemSchema } from './errors';
import { session, type Tokens } from './session';
import { fetchAwake } from './wake';

/**
 * The single HTTP client for the gateway. Every call:
 *  - sends the in-memory access token,
 *  - waits while a sleeping free-tier server starts (see wake.ts),
 *  - on a 401, refreshes the token pair once (concurrent 401s share one refresh) and retries once,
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

async function defaultRefresh(): Promise<Tokens> {
  const refreshToken = session.refreshToken;
  if (!refreshToken) throw new SessionExpiredError();
  const res = await fetchAwake(`${API_BASE}/auth/refresh`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
    body: JSON.stringify({ refreshToken }),
  });
  if (!res.ok) throw new SessionExpiredError();
  const json = (await res.json()) as Partial<Tokens>;
  if (typeof json.accessToken !== 'string' || typeof json.refreshToken !== 'string') {
    throw new SessionExpiredError();
  }
  return { accessToken: json.accessToken, refreshToken: json.refreshToken };
}

let refreshFn: RefreshFn = defaultRefresh;

/** Test seam. */
export function setRefreshFn(fn: RefreshFn | null) {
  refreshFn = fn ?? defaultRefresh;
}

/**
 * Refreshes the token pair. Concurrent callers share one in-flight refresh, because the
 * identity service rotates refresh tokens and treats a reused one as theft (it revokes the family).
 */
export function refreshSession(): Promise<boolean> {
  refreshInFlight ??= refreshFn()
    .then((tokens) => {
      session.set(tokens);
      return true;
    })
    .catch(() => {
      session.clear();
      onSessionExpired?.();
      return false;
    })
    .finally(() => {
      refreshInFlight = null;
    });
  return refreshInFlight;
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
  let res = await fetchAwake(`${API_BASE}${path}`, buildInit(options, accept));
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

/** Downloads a binary (e.g. a CV PDF) with the same auth rules; returns a Blob. */
export async function requestBlob(path: string, signal?: AbortSignal): Promise<Blob> {
  const res = await send(path, { signal }, 'application/pdf, application/octet-stream');
  return res.blob();
}
