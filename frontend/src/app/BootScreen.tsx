import { Logo } from '@/components/domain/Logo';
import { en } from '@/i18n/en';

/**
 * Shown while the first route's loaders run (session restore, profile fetch). It matches the
 * splash in index.html, so the hand-over from static HTML to React does not jump.
 */
export function BootScreen() {
  return (
    <div className="grid min-h-dvh place-items-center bg-canvas text-ink">
      <div className="flex flex-col items-center gap-4" role="status" aria-label={en.app.loading}>
        <Logo size={56} animated />
        <div className="flex flex-col items-center gap-1">
          <span className="font-display text-xl font-semibold tracking-tight">{en.app.name}</span>
          <span className="text-sm text-ink-3">{en.app.sweeping}</span>
        </div>
      </div>
    </div>
  );
}
