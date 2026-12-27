import { useSyncExternalStore } from 'react';

/** Chrome, Edge and Samsung Internet hand this over when the site can be installed; it is theirs to show. */
interface InstallPrompt extends Event {
  prompt: () => Promise<void>;
  userChoice: Promise<{ outcome: 'accepted' | 'dismissed' }>;
}

let waiting: InstallPrompt | null = null;
const listeners = new Set<() => void>();
const tell = () => {
  listeners.forEach((l) => {
    l();
  });
};

/** Called before the app starts, because the browser offers this once and early. */
export function watchInstall() {
  window.addEventListener('beforeinstallprompt', (event) => {
    event.preventDefault();
    waiting = event as InstallPrompt;
    tell();
  });
  window.addEventListener('appinstalled', () => {
    waiting = null;
    tell();
  });
}

const installed = () =>
  window.matchMedia('(display-mode: standalone)').matches ||
  (navigator as { standalone?: boolean }).standalone === true;

/** iPhone and iPad have no install button to offer, only the share sheet; iPads call themselves Macs. */
const isApple = () =>
  /iPhone|iPad|iPod/.test(navigator.userAgent) ||
  (navigator.userAgent.includes('Macintosh') && navigator.maxTouchPoints > 1);

export type InstallWay = 'installed' | 'button' | 'share-sheet' | 'none';

const way = (): InstallWay =>
  installed() ? 'installed' : waiting ? 'button' : isApple() ? 'share-sheet' : 'none';

export function useInstall(): { way: InstallWay; install: () => Promise<boolean> } {
  const now = useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    way,
    () => 'none' as const,
  );
  return {
    way: now,
    install: async () => {
      const prompt = waiting;
      if (!prompt) return false;
      // The browser takes an offer only once, whatever the answer.
      waiting = null;
      await prompt.prompt();
      const { outcome } = await prompt.userChoice;
      tell();
      return outcome === 'accepted';
    },
  };
}
