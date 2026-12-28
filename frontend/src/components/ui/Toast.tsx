import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { createPortal } from 'react-dom';
import { cn } from '@/lib/cn';
import { en } from '@/i18n/en';
import { IconButton } from './Button';
import { messageBox } from './messageHost';
import { ToastContext, type ToastAction, type ToastOptions, type ToastTone as Tone } from './toastContext';

interface Toast {
  id: number;
  message: string;
  tone: Tone;
  durationMs: number;
  action?: ToastAction | undefined;
  onGone?: (() => void) | undefined;
}

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<Toast[]>([]);
  // A pointer resting on the messages, or the focus inside them, stops their clocks: reading one, or
  // reaching for its Undo, must not be a race.
  const [held, setHeld] = useState(false);
  const next = useRef(1);
  const drop = useCallback((id: number) => {
    setToasts((ts) => ts.filter((t) => t.id !== id));
    setHeld(false);
  }, []);
  const show = useCallback((message: string, tone: Tone = 'info', options: ToastOptions = {}) => {
    const toast: Toast = {
      id: next.current++,
      message,
      tone,
      durationMs: options.durationMs ?? (tone === 'error' ? 8000 : 4500),
      action: options.action,
      onGone: options.onGone,
    };
    setToasts((ts) => {
      // The same line twice says nothing new: the first one makes room and the clock starts again.
      const rest = toast.action
        ? ts
        : ts.filter((t) => t.action !== undefined || t.message !== message || t.tone !== tone);
      return [...rest.slice(-2), toast];
    });
  }, []);
  const api = useMemo(() => ({ show }), [show]);
  return (
    <ToastContext.Provider value={api}>
      {children}
      {/* Above the phone's bottom bar and any bar of buttons on top of it (useActionBar), or in the open window. */}
      {createPortal(
        <div
          aria-live="polite"
          onPointerEnter={() => {
            setHeld(true);
          }}
          onPointerLeave={() => {
            setHeld(false);
          }}
          onFocus={() => {
            setHeld(true);
          }}
          onBlur={() => {
            setHeld(false);
          }}
          className="toast-stack pointer-events-none fixed inset-x-0 z-50 flex flex-col items-center gap-2 px-4"
        >
          {toasts.map((t) => (
            <ToastCard key={t.id} toast={t} held={held} onDrop={drop} />
          ))}
        </div>,
        messageBox(),
      )}
    </ToastContext.Provider>
  );
}

function ToastCard({
  toast: t,
  held,
  onDrop,
}: {
  toast: Toast;
  held: boolean;
  onDrop: (id: number) => void;
}) {
  const left = useRef(t.durationMs);
  useEffect(() => {
    if (held) return;
    const started = Date.now();
    const timer = window.setTimeout(() => {
      onDrop(t.id);
    }, left.current);
    return () => {
      window.clearTimeout(timer);
      // Never gone the moment the pointer leaves it.
      left.current = Math.max(1200, left.current - (Date.now() - started));
    };
  }, [held, onDrop, t.id]);

  // Whatever takes the message away (its clock, the X, a newer one) ends the chance to undo.
  const pressed = useRef(false);
  const { onGone } = t;
  const alive = useRef(false);
  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
      // Strict mode mounts twice in development: only a card that stays away counts.
      queueMicrotask(() => {
        if (!alive.current && !pressed.current) onGone?.();
      });
    };
  }, [onGone]);

  return (
    <div
      role={t.tone === 'error' ? 'alert' : 'status'}
      className={cn(
        'pointer-events-auto flex max-w-md items-center gap-3 rounded-md border bg-surface py-2 pr-2 pl-4 text-sm text-ink shadow-[var(--shadow-overlay)]',
        t.tone === 'error' ? 'border-danger' : t.tone === 'success' ? 'border-success' : 'border-line-strong',
      )}
    >
      <span className={cn(t.tone !== 'error' && !t.action && 'pointer-coarse:py-1 pointer-coarse:pr-2')}>
        {t.message}
      </span>
      {t.action && (
        <button
          type="button"
          className="shrink-0 rounded-sm px-2 py-1 text-sm font-semibold whitespace-nowrap text-accent-strong hover:bg-raised pointer-coarse:min-h-11"
          onClick={() => {
            pressed.current = true;
            t.action?.onClick();
            onDrop(t.id);
          }}
        >
          {t.action.label}
        </button>
      )}
      <IconButton
        icon="x"
        size="sm"
        // On a phone a short message goes by itself; what needs reading or an answer keeps its X.
        className={cn(t.tone !== 'error' && !t.action && 'pointer-coarse:hidden')}
        label={en.app.close}
        onClick={() => {
          onDrop(t.id);
        }}
      />
    </div>
  );
}
