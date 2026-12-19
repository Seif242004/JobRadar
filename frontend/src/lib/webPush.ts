/**
 * Subscribes this browser to Web Push with the server's VAPID key. The push worker lives at
 * /push-sw.js with its own scope, so it never competes with the mock-mode service worker.
 */
export function webPushSupported(): boolean {
  return (
    typeof window !== 'undefined' &&
    'serviceWorker' in navigator &&
    'PushManager' in window &&
    'Notification' in window
  );
}

/** iPhone or iPad, including iPadOS that reports itself as a Mac. */
export function isIos(): boolean {
  if (typeof navigator === 'undefined') return false;
  const ua = navigator.userAgent;
  return /iPad|iPhone|iPod/.test(ua) || (ua.includes('Macintosh') && navigator.maxTouchPoints > 1);
}

/** Opened from the Home Screen rather than in a browser tab. */
export function isStandalone(): boolean {
  if (typeof window === 'undefined') return false;
  const legacy = (navigator as Navigator & { standalone?: boolean }).standalone === true;
  return (
    legacy ||
    (typeof window.matchMedia === 'function' && window.matchMedia('(display-mode: standalone)').matches)
  );
}

/**
 * What stands between this device and push alerts. iPhones only offer Web Push to sites added to the
 * Home Screen (iOS 16.4 or newer), so Safari in a tab shows no PushManager at all.
 */
export function pushBlocker(): 'none' | 'add-to-home-screen' | 'update-ios' | 'unsupported' {
  if (webPushSupported()) return 'none';
  if (isIos()) return isStandalone() ? 'update-ios' : 'add-to-home-screen';
  return 'unsupported';
}

function base64UrlToBytes(value: string): Uint8Array<ArrayBuffer> {
  const padded = (value + '='.repeat((4 - (value.length % 4)) % 4)).replace(/-/g, '+').replace(/_/g, '/');
  const raw = atob(padded);
  const bytes = new Uint8Array(new ArrayBuffer(raw.length));
  for (let i = 0; i < raw.length; i++) bytes[i] = raw.charCodeAt(i);
  return bytes;
}

export class PushPermissionDenied extends Error {
  constructor() {
    super('Notifications are blocked for this site. Allow them in your browser settings and try again.');
    this.name = 'PushPermissionDenied';
  }
}

/**
 * Asks for permission first, while the tap that started this still counts: Safari on iPhone only shows
 * the prompt straight after a tap, so the server's key is fetched afterwards.
 */
export async function subscribeToPush(publicKey: () => Promise<string>) {
  const permission = await Notification.requestPermission();
  if (permission !== 'granted') throw new PushPermissionDenied();
  const key = await publicKey();
  const registration = await navigator.serviceWorker.register(`${import.meta.env.BASE_URL}push-sw.js`, {
    scope: `${import.meta.env.BASE_URL}push/`,
  });
  const existing = await registration.pushManager.getSubscription();
  const subscription =
    existing ??
    (await registration.pushManager.subscribe({
      userVisibleOnly: true,
      applicationServerKey: base64UrlToBytes(key),
    }));
  const json = subscription.toJSON();
  const p256dh = json.keys?.p256dh;
  const auth = json.keys?.auth;
  if (!json.endpoint || !p256dh || !auth) throw new Error('This browser did not return push keys.');
  return { endpoint: json.endpoint, keys: { p256dh, auth } };
}

/**
 * A tapped alert asks an open JobRadar window to show the job. Only links on this site's own app path
 * are followed, so a message can never send the page anywhere else.
 */
export function followPushClicks(go: (url: string) => void = (url) => window.location.assign(url)) {
  if (typeof navigator === 'undefined' || !('serviceWorker' in navigator)) return;
  navigator.serviceWorker.addEventListener('message', (event: MessageEvent) => {
    const data: unknown = event.data;
    if (!data || typeof data !== 'object' || (data as { type?: unknown }).type !== 'jobradar:open') return;
    const raw = (data as { url?: unknown }).url;
    if (typeof raw !== 'string') return;
    const base = new URL(import.meta.env.BASE_URL, window.location.origin);
    let target: URL;
    try {
      target = new URL(raw, base);
    } catch {
      return;
    }
    if (target.origin !== base.origin || !target.pathname.startsWith(base.pathname)) return;
    go(target.href);
  });
}
