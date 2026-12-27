import { useEffect } from 'react';
import { useBlocker } from 'react-router';
import { en } from '@/i18n/en';
import { settings as settingsText } from '@/i18n/settings';
import { cn } from '@/lib/cn';
import { useActionBar } from '@/lib/useActionBar';
import { Button } from './Button';
import { Dialog } from './Dialog';

const t = settingsText;

/**
 * Save for a long form. While there are changes it sticks to the bottom of the screen, above the
 * phone's tab bar, with Discard beside it; leaving the page (or the tab of settings the form is on)
 * then asks first, so nothing typed is lost by a stray tap.
 */
export function SaveBar({
  dirty,
  saving,
  onDiscard,
}: {
  dirty: boolean;
  saving: boolean;
  onDiscard: () => void;
}) {
  const bar = useActionBar<HTMLDivElement>(dirty);
  const blocker = useBlocker(
    ({ currentLocation: a, nextLocation: b }) =>
      dirty && !saving && (a.pathname !== b.pathname || a.search !== b.search),
  );
  useEffect(() => {
    if (!dirty) return;
    const ask = (e: BeforeUnloadEvent) => {
      e.preventDefault();
    };
    window.addEventListener('beforeunload', ask);
    return () => {
      window.removeEventListener('beforeunload', ask);
    };
  }, [dirty]);
  return (
    <>
      <div
        ref={bar}
        className={cn(
          dirty &&
            'bar-follow sticky bottom-[var(--bar-h,calc(4rem+env(safe-area-inset-bottom)+var(--vv-lift,0px)))] z-20 -mx-4 flex items-center gap-3 border-t border-line bg-surface px-4 py-3 md:bottom-0 md:mx-0 md:px-0',
        )}
      >
        <Button type="submit" variant="primary" disabled={!dirty} loading={saving}>
          {en.app.save}
        </Button>
        {dirty && (
          <>
            <Button variant="ghost" onClick={onDiscard}>
              {t.discard}
            </Button>
            <span className="text-sm text-ink-3">{t.unsaved}</span>
          </>
        )}
      </div>
      <Dialog
        open={blocker.state === 'blocked'}
        onClose={() => blocker.reset?.()}
        title={t.leaveTitle}
        footer={
          <>
            <Button variant="ghost" onClick={() => blocker.proceed?.()}>
              {t.leaveAnyway}
            </Button>
            <Button variant="primary" onClick={() => blocker.reset?.()}>
              {t.leaveStay}
            </Button>
          </>
        }
      >
        <p>{t.leaveBody}</p>
      </Dialog>
    </>
  );
}
