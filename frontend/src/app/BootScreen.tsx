import { en } from '@/i18n/en';

/**
 * Shown while the first route's loaders run (session restore, profile fetch). It matches the
 * splash in index.html, so the hand-over from static HTML to React does not jump.
 */
export function BootScreen() {
  return (
    <div className="grid min-h-dvh place-items-center bg-canvas text-ink">
      <div className="flex flex-col items-center gap-3.5" role="status" aria-label={en.app.loading}>
        <svg width="64" height="64" viewBox="0 0 64 64" aria-hidden>
          <circle cx="32" cy="32" r="30" fill="var(--scope-bg)" />
          <circle cx="32" cy="32" r="20" fill="none" stroke="var(--scope-ring)" strokeWidth="2" />
          <circle cx="32" cy="32" r="28.4" fill="none" stroke="var(--scope-ring)" strokeWidth="2" />
          <g className="boot-sweep">
            <path d="M32 32 L32 3 A29 29 0 0 1 55 14.4 Z" fill="#3fb27f" opacity="0.35" />
            <path d="M32 32 L55 14.4" stroke="#3fb27f" strokeWidth="2.5" strokeLinecap="round" />
          </g>
          <circle cx="41" cy="23" r="4.5" fill="#f2555a" />
        </svg>
        <span className="font-display text-[22px] font-semibold">{en.app.name}</span>
        <span className="text-sm text-ink-2">{en.app.sweeping}</span>
      </div>
    </div>
  );
}
