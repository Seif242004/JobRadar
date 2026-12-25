import { QueryClient } from '@tanstack/react-query';
import { describe, expect, it } from 'vitest';
import { qk } from '@/api/queryKeys';
import { session } from '@/lib/http/session';
import { isKept, keepLastSeen, restoreLastSeen, saveLastSeen } from './lastSeen';

const NOW = 1_800_000_000_000;
const HOUR = 60 * 60_000;
const radarKey = [...qk.matches.radar(), 21];

function signIn() {
  session.set({ accessToken: 'a', refreshToken: 'r' });
}

function visited() {
  const client = new QueryClient();
  client.setQueryData(radarKey, { items: [{ postingId: 'p1', ageMinutes: 5 }] }, { updatedAt: NOW });
  client.setQueryData(qk.profile, { fullName: 'Sample' }, { updatedAt: NOW });
  client.setQueryData(qk.cv.list(), { items: ['private'] }, { updatedAt: NOW });
  return client;
}

describe('lastSeen', () => {
  it('opens with the lists of the last visit, older by the time that passed, and due for a refresh', () => {
    signIn();
    saveLastSeen(visited(), NOW);

    const next = new QueryClient();
    restoreLastSeen(next, NOW + 2 * HOUR);

    expect(next.getQueryData(radarKey)).toEqual({ items: [{ postingId: 'p1', ageMinutes: 125 }] });
    expect(next.getQueryState(radarKey)?.dataUpdatedAt).toBe(NOW);
    expect(next.getQueryData(qk.profile)).toEqual({ fullName: 'Sample' });
  });

  it('never writes CVs, chats or e-mail drafts to the browser', () => {
    signIn();
    saveLastSeen(visited(), NOW);

    expect(localStorage.getItem('jobradar.lastSeen')).toContain('Sample');
    expect(localStorage.getItem('jobradar.lastSeen')).not.toContain('private');
    expect(isKept(qk.agent.list)).toBe(false);
    expect(isKept(qk.matches.detail('p1'))).toBe(false);
    expect(isKept(qk.cvPreferences)).toBe(false);
    expect(isKept(qk.notificationPrefs)).toBe(false);
  });

  it('forgets everything on sign-out', () => {
    signIn();
    const client = visited();
    const stop = keepLastSeen(client);
    saveLastSeen(client, NOW);

    session.clear();
    session.set({ accessToken: 'b', refreshToken: 'someone else' });

    const next = new QueryClient();
    restoreLastSeen(next, NOW);
    expect(next.getQueryData(qk.profile)).toBeUndefined();
    stop();
  });

  it('drops lists that are a week old or belong to another version of the site', () => {
    signIn();
    saveLastSeen(visited(), NOW);
    const next = new QueryClient();
    restoreLastSeen(next, NOW + 8 * 24 * HOUR);
    expect(next.getQueryData(qk.profile)).toBeUndefined();

    saveLastSeen(visited(), NOW);
    const key = 'jobradar.lastSeen';
    const stored = JSON.parse(localStorage.getItem(key) ?? '{}') as Record<string, unknown>;
    localStorage.setItem(key, JSON.stringify({ ...stored, build: 'older' }));
    restoreLastSeen(next, NOW);
    expect(next.getQueryData(qk.profile)).toBeUndefined();
  });
});
