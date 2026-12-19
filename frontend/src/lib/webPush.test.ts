import { afterEach, describe, expect, it, vi } from 'vitest';
import { followPushClicks, pushBlocker } from './webPush';

const IPHONE =
  'Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 Version/18.1 Safari/604.1';

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe('pushBlocker', () => {
  it('asks iPhone users in a Safari tab to add JobRadar to the Home Screen', () => {
    vi.spyOn(navigator, 'userAgent', 'get').mockReturnValue(IPHONE);
    // Safari in a tab has no PushManager.
    expect('PushManager' in window).toBe(false);
    expect(pushBlocker()).toBe('add-to-home-screen');
  });

  it('asks for a newer iOS when the Home Screen app still has no push', () => {
    vi.spyOn(navigator, 'userAgent', 'get').mockReturnValue(IPHONE);
    vi.stubGlobal('matchMedia', (q: string) => ({ matches: q === '(display-mode: standalone)' }));
    expect(pushBlocker()).toBe('update-ios');
  });

  it('stays quiet on a desktop browser without push', () => {
    expect(pushBlocker()).toBe('unsupported');
  });
});

describe('followPushClicks', () => {
  it('only follows links inside the app', () => {
    const listeners: ((e: MessageEvent) => void)[] = [];
    Object.defineProperty(navigator, 'serviceWorker', {
      configurable: true,
      value: { addEventListener: (_: string, fn: (e: MessageEvent) => void) => listeners.push(fn) },
    });
    const go = vi.fn();
    followPushClicks(go);
    const send = (data: unknown) => listeners.forEach((fn) => fn({ data } as MessageEvent));

    send({ type: 'jobradar:open', url: `${window.location.origin}/postings/42` });
    send({ type: 'jobradar:open', url: 'https://evil.example/postings/42' });
    send({ type: 'other', url: `${window.location.origin}/x` });

    expect(go).toHaveBeenCalledTimes(1);
    expect(go).toHaveBeenCalledWith(`${window.location.origin}/postings/42`);
    Reflect.deleteProperty(navigator, 'serviceWorker');
  });
});
