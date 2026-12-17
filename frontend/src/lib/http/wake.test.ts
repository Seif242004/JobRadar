import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { server } from '@/mocks/server';
import { WAKE_LIMIT_MS, fetchAwake, wakeState } from './wake';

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
