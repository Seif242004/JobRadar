import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { server } from '@/mocks/server';
import { BUSY_LIMIT_MS, WAKE_LIMIT_MS, fetchAwake, wakeState } from './wake';

const starting = () =>
  HttpResponse.json(
    { status: 'starting' },
    { status: 503, headers: { 'X-JobRadar-Starting': 'true', 'Retry-After': '1' } },
  );

describe('fetchAwake', () => {
  it('waits through "starting" answers and reports the wake-up while it lasts', async () => {
    let calls = 0;
    server.use(
      http.get('/api/wake', () => {
        calls += 1;
        return calls < 3 ? starting() : HttpResponse.json({ ok: true });
      }),
    );
    const seen: (number | null)[] = [];
    const stop = wakeState.subscribe(() => seen.push(wakeState.wakingSince));
    const res = await fetchAwake('/api/wake', {}, Date.now, () => Promise.resolve());
    stop();
    expect(res.status).toBe(200);
    expect(calls).toBe(3);
    expect(seen).toHaveLength(2);
    expect(seen[0]).not.toBeNull();
    expect(seen[1]).toBeNull();
  });

  it('comes back to a busy server quietly, and gives up after a while', async () => {
    let calls = 0;
    const busy = () => {
      calls += 1;
      return new HttpResponse(null, {
        status: 503,
        headers: { 'X-JobRadar-Busy': 'true', 'Retry-After': '4' },
      });
    };
    server.use(http.get('/api/full', () => (calls < 2 ? busy() : HttpResponse.json({ ok: true }))));
    const waits: number[] = [];
    let seen = 0;
    const stop = wakeState.subscribe(() => (seen += 1));
    const res = await fetchAwake('/api/full', {}, Date.now, (ms) => {
      waits.push(ms);
      return Promise.resolve();
    });
    stop();
    expect(res.status).toBe(200);
    expect(seen).toBe(0);
    expect(waits).toHaveLength(2);
    for (const ms of waits) {
      expect(ms).toBeGreaterThanOrEqual(3000);
      expect(ms).toBeLessThanOrEqual(5000);
    }

    server.use(http.get('/api/always-full', busy));
    let clock = 0;
    const last = await fetchAwake(
      '/api/always-full',
      {},
      () => clock,
      (ms) => {
        clock += ms;
        return Promise.resolve();
      },
    );
    expect(last.status).toBe(503);
    expect(clock).toBeGreaterThanOrEqual(BUSY_LIMIT_MS);
  });

  it('passes other errors straight through', async () => {
    let calls = 0;
    server.use(
      http.get('/api/down', () => {
        calls += 1;
        return HttpResponse.json({ title: 'Down' }, { status: 503 });
      }),
    );
    const res = await fetchAwake('/api/down', {}, Date.now, () => Promise.resolve());
    expect(res.status).toBe(503);
    expect(calls).toBe(1);
    expect(wakeState.wakingSince).toBeNull();
  });

  it('gives up after the wake limit and returns the last answer', async () => {
    server.use(http.get('/api/asleep', starting));
    let clock = 0;
    const res = await fetchAwake(
      '/api/asleep',
      {},
      () => clock,
      () => {
        clock += WAKE_LIMIT_MS / 2;
        return Promise.resolve();
      },
    );
    expect(res.status).toBe(503);
    expect(wakeState.wakingSince).toBeNull();
  });
});
