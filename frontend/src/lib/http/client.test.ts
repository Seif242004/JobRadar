import { http, HttpResponse } from 'msw';
import { describe, expect, it, vi } from 'vitest';
import { z } from 'zod';
import { server } from '@/mocks/server';
import { request, setSessionExpiredHandler } from './client';
import { ApiError, ContractError, ServerUnavailableError, SessionExpiredError } from './errors';
import { session } from './session';

const okSchema = z.object({ ok: z.literal(true) });

/** A protected endpoint that only accepts the token "fresh", plus a refresh endpoint that counts calls. */
function protectedApi(
  refresh: () => Response = () => HttpResponse.json({ accessToken: 'fresh', refreshToken: 'r2' }),
) {
  const counts = { thing: 0, refresh: 0, refreshBodies: [] as unknown[] };
  server.use(
    http.get('/api/thing', ({ request: req }) => {
      counts.thing += 1;
      return req.headers.get('Authorization') === 'Bearer fresh'
        ? HttpResponse.json({ ok: true })
        : HttpResponse.json({ title: 'Expired' }, { status: 401 });
    }),
    http.post('/api/auth/refresh', async ({ request: req }) => {
      counts.refresh += 1;
      counts.refreshBodies.push(await req.json());
      return refresh();
    }),
  );
  return counts;
}

describe('api client', () => {
  it('sends the access token and parses the body with the schema', async () => {
    session.set({ accessToken: 'fresh', refreshToken: 'r1' });
    const counts = protectedApi();
    await expect(request('/thing', { schema: okSchema })).resolves.toEqual({ ok: true });
    expect(counts.refresh).toBe(0);
  });

  it('refreshes once on 401 and retries the request with the new token', async () => {
    session.set({ accessToken: 'stale', refreshToken: 'r1' });
    const counts = protectedApi();
    await expect(request('/thing', { schema: okSchema })).resolves.toEqual({ ok: true });
    expect(counts.refresh).toBe(1);
    expect(counts.thing).toBe(2);
    expect(counts.refreshBodies[0]).toEqual({ refreshToken: 'r1' });
    expect(session.accessToken).toBe('fresh');
    expect(localStorage.getItem('jobradar.refreshToken')).toBe('r2');
  });

  it('shares one refresh between concurrent 401s, so a rotated token is never reused', async () => {
    session.set({ accessToken: 'stale', refreshToken: 'r1' });
    const counts = protectedApi();
    const results = await Promise.all([1, 2, 3].map(() => request('/thing', { schema: okSchema })));
    expect(results).toHaveLength(3);
    expect(counts.refresh).toBe(1);
  });

  it('retries only once: a second 401 ends the session', async () => {
    session.set({ accessToken: 'stale', refreshToken: 'r1' });
    // The refresh succeeds but returns a token the endpoint still rejects.
    const counts = protectedApi(() => HttpResponse.json({ accessToken: 'also-stale', refreshToken: 'r2' }));
    const expired = vi.fn();
    setSessionExpiredHandler(expired);
    await expect(request('/thing')).rejects.toBeInstanceOf(SessionExpiredError);
    expect(counts.thing).toBe(2);
    expect(counts.refresh).toBe(1);
    expect(session.isSignedIn).toBe(false);
    expect(localStorage.getItem('jobradar.refreshToken')).toBeNull();
    expect(expired).toHaveBeenCalled();
  });

  it('clears the session and notifies when the refresh itself fails', async () => {
    session.set({ accessToken: 'stale', refreshToken: 'revoked' });
    const counts = protectedApi(() => HttpResponse.json({ title: 'Reused token' }, { status: 401 }));
    const expired = vi.fn();
    setSessionExpiredHandler(expired);
    await expect(request('/thing')).rejects.toBeInstanceOf(SessionExpiredError);
    expect(counts.thing).toBe(1);
    expect(session.refreshToken).toBeNull();
    expect(expired).toHaveBeenCalledTimes(1);
  });

  it('keeps the session when the server fails the refresh with a 5xx', async () => {
    session.set({ accessToken: 'stale', refreshToken: 'r1' });
    const counts = protectedApi(() => HttpResponse.json({ title: 'Boom' }, { status: 500 }));
    const expired = vi.fn();
    setSessionExpiredHandler(expired);
    await expect(request('/thing')).rejects.toBeInstanceOf(ServerUnavailableError);
    expect(counts.refresh).toBe(1);
    expect(session.refreshToken).toBe('r1');
    expect(expired).not.toHaveBeenCalled();
  });

  it('keeps the session when the refresh cannot reach the server', async () => {
    session.set({ accessToken: 'stale', refreshToken: 'r1' });
    protectedApi(() => HttpResponse.error());
    const expired = vi.fn();
    setSessionExpiredHandler(expired);
    await expect(request('/thing')).rejects.toBeInstanceOf(ServerUnavailableError);
    expect(session.refreshToken).toBe('r1');
    expect(expired).not.toHaveBeenCalled();
  });

  it('refreshes with the stored token after a failed try, so the next request recovers', async () => {
    session.set({ accessToken: 'stale', refreshToken: 'r1' });
    let fail = true;
    const counts = protectedApi(() =>
      fail
        ? HttpResponse.json({ title: 'Down' }, { status: 502 })
        : HttpResponse.json({ accessToken: 'fresh', refreshToken: 'r2' }),
    );
    await expect(request('/thing')).rejects.toBeInstanceOf(ServerUnavailableError);
    fail = false;
    await expect(request('/thing', { schema: okSchema })).resolves.toEqual({ ok: true });
    expect(counts.refreshBodies).toEqual([{ refreshToken: 'r1' }, { refreshToken: 'r1' }]);
    expect(session.refreshToken).toBe('r2');
  });

  it('does not try to refresh on public endpoints', async () => {
    const counts = protectedApi();
    await expect(request('/thing', { auth: false })).rejects.toBeInstanceOf(ApiError);
    expect(counts.refresh).toBe(0);
  });

  it('turns problem+json into an ApiError with a code', async () => {
    session.set({ accessToken: 'fresh', refreshToken: 'r1' });
    server.use(
      http.post('/api/applications/x/approve', () =>
        HttpResponse.json(
          {
            type: 'https://jobradar.dev/problems/daily-cap-reached',
            title: 'Cap reached',
            status: 409,
            detail: 'Try tomorrow.',
          },
          { status: 409 },
        ),
      ),
    );
    const error = await request('/applications/x/approve', { method: 'POST' }).catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect((error as ApiError).status).toBe(409);
    expect((error as ApiError).code).toBe('daily-cap-reached');
    expect((error as ApiError).message).toBe('Try tomorrow.');
  });

  it('waits and asks again when the front door says too many at once', async () => {
    session.set({ accessToken: 'fresh', refreshToken: 'r1' });
    let asked = 0;
    server.use(
      http.get('/api/thing', () => {
        asked += 1;
        return asked === 1 ? new HttpResponse(null, { status: 429 }) : HttpResponse.json({ ok: true });
      }),
    );
    await expect(request('/thing', { schema: okSchema })).resolves.toEqual({ ok: true });
    expect(asked).toBe(2);
  });

  it('says something a person can use when the answer has no words', async () => {
    session.set({ accessToken: 'fresh', refreshToken: 'r1' });
    server.use(http.get('/api/thing', () => new HttpResponse(null, { status: 403 })));
    await expect(request('/thing')).rejects.toThrow('Your account is not allowed to do this.');
  });

  it('fails loudly when a response breaks its contract', async () => {
    session.set({ accessToken: 'fresh', refreshToken: 'r1' });
    server.use(http.get('/api/thing', () => HttpResponse.json({ ok: 'yes' })));
    vi.spyOn(console, 'error').mockImplementation(() => undefined);
    await expect(request('/thing', { schema: okSchema })).rejects.toBeInstanceOf(ContractError);
  });

  it('sends an Idempotency-Key when asked', async () => {
    session.set({ accessToken: 'fresh', refreshToken: 'r1' });
    let key: string | null = null;
    server.use(
      http.post('/api/cv', ({ request: req }) => {
        key = req.headers.get('Idempotency-Key');
        return new HttpResponse(null, { status: 204 });
      }),
    );
    await request('/cv', { method: 'POST', body: {}, idempotencyKey: 'abc-123' });
    expect(key).toBe('abc-123');
  });
});
