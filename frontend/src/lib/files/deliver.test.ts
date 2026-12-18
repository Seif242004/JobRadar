import { afterEach, describe, expect, it, vi } from 'vitest';
import { deliverFile, isAppleTouch } from './deliver';

const IPHONE = 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_2 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148';
const MAC =
  'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 Version/18.2 Safari/605.1.15';

function pretend(userAgent: string, maxTouchPoints: number, share?: (data: ShareData) => Promise<void>) {
  Object.defineProperty(navigator, 'userAgent', { value: userAgent, configurable: true });
  Object.defineProperty(navigator, 'maxTouchPoints', { value: maxTouchPoints, configurable: true });
  Object.defineProperty(navigator, 'share', { value: share, configurable: true });
  Object.defineProperty(navigator, 'canShare', { value: share ? () => true : undefined, configurable: true });
}

const pdf = () => new Blob(['%PDF-1.4'], { type: 'application/pdf' });

afterEach(() => {
  vi.restoreAllMocks();
  for (const key of ['share', 'canShare', 'userAgent', 'maxTouchPoints'])
    Reflect.deleteProperty(navigator, key);
});

describe('isAppleTouch', () => {
  it('knows an iPhone, and an iPad that calls itself a Mac', () => {
    expect(isAppleTouch({ userAgent: IPHONE, maxTouchPoints: 5 })).toBe(true);
    expect(isAppleTouch({ userAgent: MAC, maxTouchPoints: 5 })).toBe(true);
    expect(isAppleTouch({ userAgent: MAC, maxTouchPoints: 0 })).toBe(false);
  });
});

describe('deliverFile', () => {
  it('opens the share sheet with the file on an iPhone', async () => {
    const share = vi.fn<(data: ShareData) => Promise<void>>().mockResolvedValue(undefined);
    pretend(IPHONE, 5, share);
    await expect(deliverFile(pdf(), 'Seif - Acme.pdf')).resolves.toBe('shared');
    const data = share.mock.calls[0]?.[0];
    // Only the file: a title or text would land next to it as a stray .txt in Save to Files.
    expect(data && Object.keys(data)).toEqual(['files']);
    const files = data?.files ?? [];
    expect(files[0]?.name).toBe('Seif - Acme.pdf');
    expect(files[0]?.type).toBe('application/pdf');
  });

  it('asks for another tap when Safari says the first one has passed', async () => {
    pretend(IPHONE, 5, () => Promise.reject(new DOMException('no gesture', 'NotAllowedError')));
    await expect(deliverFile(pdf(), 'cv.pdf')).resolves.toBe('needs-tap');
  });

  it('does nothing more when the person closes the share sheet', async () => {
    pretend(IPHONE, 5, () => Promise.reject(new DOMException('closed', 'AbortError')));
    await expect(deliverFile(pdf(), 'cv.pdf')).resolves.toBe('cancelled');
  });

  it('downloads through a link on a computer', async () => {
    const share = vi.fn();
    pretend(MAC, 0, share);
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
    URL.createObjectURL = vi.fn(() => 'blob:cv');
    await expect(deliverFile(pdf(), 'cv.pdf')).resolves.toBe('saved');
    expect(share).not.toHaveBeenCalled();
    expect(click).toHaveBeenCalledTimes(1);
  });
});
