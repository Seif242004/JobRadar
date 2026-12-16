import { useCallback, useMemo, useRef, useState, type ReactNode } from 'react';
import { cn } from '@/lib/cn';
import { en } from '@/i18n/en';
import { IconButton } from './Button';
import { ToastContext, type ToastAction, type ToastOptions, type ToastTone as Tone } from './toastContext';

interface Toast {
  id: number;
  message: string;
  tone: Tone;
  action?: ToastAction;
}

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<Toast[]>([]);
  const next = useRef(1);
  const dismiss = useCallback((id: number) => {
    setToasts((ts) => ts.filter((t) => t.id !== id));
  }, []);
  const show = useCallback(
    (message: string, tone: Tone = 'info', options: ToastOptions = {}) => {
      const id = next.current++;
      setToasts((ts) => [...ts.slice(-2), { id, message, tone, action: options.action }]);
      window.setTimeout(
        () => {
          dismiss(id);
        },
        options.durationMs ?? (tone === 'error' ? 8000 : 4500),
      );
    },
    [dismiss],
  );
  const api = useMemo(() => ({ show }), [show]);
  return (
    <ToastContext.Provider value={api}>
      {children}
      <div
        aria-live="polite"
        className="pointer-events-none fixed inset-x-0 bottom-20 z-50 flex flex-col items-center gap-2 px-4 md:bottom-6"
      >
        {toasts.map((t) => (
          <div
            key={t.id}
            role={t.tone === 'error' ? 'alert' : 'status'}
            className={cn(
              'pointer-events-auto flex max-w-md items-center gap-3 rounded-md border bg-surface py-2 pr-2 pl-4 text-sm text-ink shadow-[var(--shadow-overlay)]',
              t.tone === 'error'
                ? 'border-danger'
                : t.tone === 'success'
                  ? 'border-success'
                  : 'border-line-strong',
            )}
          >
            <span>{t.message}</span>
            {t.action && (
              <button
                type="button"
                className="rounded-sm px-2 py-1 text-sm font-semibold text-accent-strong hover:bg-raised"
                onClick={() => {
                  t.action?.onClick();
                  dismiss(t.id);
                }}
              >
                {t.action.label}
              </button>
            )}
            <IconButton
              icon="x"
              size="sm"
              label={en.app.close}
              onClick={() => {
                dismiss(t.id);
              }}
            />
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  );
}
