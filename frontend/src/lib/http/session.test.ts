import { afterEach, beforeEach, expect, it, vi } from 'vitest';

const token = (secondsLeft: number) =>
  `h.${btoa(JSON.stringify({ sub: 'u', exp: Math.floor(Date.now() / 1000) + secondsLeft })).replace(/=+$/, '')}.s`;

/** A reload: the module starts over, the storage stays. */
async function reload() {
  vi.resetModules();
  return (await import('./session')).session;
}

beforeEach(() => {
  localStorage.clear();
});
afterEach(() => {
  localStorage.clear();
});

it('keeps the session through a reload while its token is still good', async () => {
  const access = token(600);
  (await reload()).set({ accessToken: access, refreshToken: 'r1' });

  const again = await reload();
  expect(again.isSignedIn).toBe(true);
  expect(again.accessToken).toBe(access);
});

it('asks for a new token once the kept one is about to run out, or cannot be read', async () => {
  for (const access of [token(30), token(-10), 'nonsense']) {
    (await reload()).set({ accessToken: access, refreshToken: 'r1' });
    const again = await reload();
    expect(again.accessToken).toBeNull();
    expect(again.refreshToken).toBe('r1');
  }
});

it('leaves nothing behind on sign-out', async () => {
  const session = await reload();
  session.set({ accessToken: token(600), refreshToken: 'r1' });
  session.clear();
  expect(localStorage).toHaveLength(0);
  expect((await reload()).isSignedIn).toBe(false);
});
