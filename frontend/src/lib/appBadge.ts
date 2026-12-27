/**
 * The unread count on the app's icon, where the phone or computer shows one (an installed app on Android,
 * Windows and macOS, and on an iPhone once alerts are allowed). Everywhere else this does nothing.
 */
export function setBadge(count: number) {
  const nav = navigator as {
    setAppBadge?: (n: number) => Promise<void>;
    clearAppBadge?: () => Promise<void>;
  };
  const done = count > 0 ? nav.setAppBadge?.(count) : nav.clearAppBadge?.();
  done?.catch(() => undefined);
}
