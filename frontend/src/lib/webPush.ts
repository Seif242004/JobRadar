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

export async function subscribeToPush(publicKey: string) {
  const permission = await Notification.requestPermission();
  if (permission !== 'granted') throw new PushPermissionDenied();
  const registration = await navigator.serviceWorker.register(`${import.meta.env.BASE_URL}push-sw.js`, {
    scope: `${import.meta.env.BASE_URL}push/`,
  });
  const existing = await registration.pushManager.getSubscription();
  const subscription =
    existing ??
    (await registration.pushManager.subscribe({
      userVisibleOnly: true,
      applicationServerKey: base64UrlToBytes(publicKey),
    }));
  const json = subscription.toJSON();
  const p256dh = json.keys?.p256dh;
  const auth = json.keys?.auth;
  if (!json.endpoint || !p256dh || !auth) throw new Error('This browser did not return push keys.');
  return { endpoint: json.endpoint, keys: { p256dh, auth } };
}
