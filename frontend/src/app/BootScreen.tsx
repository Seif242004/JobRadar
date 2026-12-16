import { Logo } from '@/components/domain/Logo';
import { Spinner } from '@/components/ui/Spinner';
import { en } from '@/i18n/en';

/** Shown while the first route's loaders run (session restore, profile fetch). */
export function BootScreen() {
  return (
    <div className="grid min-h-dvh place-items-center bg-canvas text-ink-2">
      <div className="flex items-center gap-3">
        <Logo size={32} />
        <Spinner size={18} label={en.app.loading} />
      </div>
    </div>
  );
}
