import { useCallback, useEffect, useId, useLayoutEffect, useRef, useState, type KeyboardEvent } from 'react';
import { Button } from '@/components/ui/Button';
import { tour as tourText } from '@/i18n/tour';
import { fmt } from '@/i18n/fmt';
import { endTour, useTourOpen } from './tourStore';

const t = tourText;
const PAD = 6;
const CARD_W = 320;
const GAP = 12;

interface Box {
  top: number;
  left: number;
  width: number;
  height: number;
}

/** The first visible element marked data-tour="name" (the rail on desktop, the bottom bar on phones). */
function findTarget(name: string): HTMLElement | null {
  if (!name) return null;
  const all = document.querySelectorAll<HTMLElement>(`[data-tour="${name}"]`);
  for (const el of all) {
    const r = el.getBoundingClientRect();
    if (r.width > 0 && r.height > 0) return el;
  }
  return null;
}

function measure(el: HTMLElement | null): Box | null {
  if (!el) return null;
  const r = el.getBoundingClientRect();
  return { top: r.top - PAD, left: r.left - PAD, width: r.width + PAD * 2, height: r.height + PAD * 2 };
}

/**
 * Places the card beside the highlighted element: to the right of the side rail, above the bottom
 * bar, otherwise below. Always clamped inside the viewport so it never runs off a phone screen.
 */
function cardPosition(box: Box | null, cardH: number): { top: number; left: number } {
  const vw = window.innerWidth;
  const vh = window.innerHeight;
  const w = Math.min(CARD_W, vw - 24);
  if (!box) return { top: Math.max(12, (vh - cardH) / 2), left: (vw - w) / 2 };
  let top: number;
  let left: number;
  if (box.left + box.width < vw * 0.3 && box.height < vh * 0.5 && box.left < 120) {
    left = box.left + box.width + GAP;
    top = box.top;
  } else if (box.top > vh / 2) {
    top = box.top - cardH - GAP;
    left = box.left + box.width / 2 - w / 2;
  } else {
    top = box.top + box.height + GAP;
    left = box.left + box.width / 2 - w / 2;
  }
  return {
    top: Math.min(Math.max(12, top), vh - cardH - 12),
    left: Math.min(Math.max(12, left), vw - w - 12),
  };
}

/**
 * A short, skippable walk through the main parts of the app (Nielsen #10, help and documentation).
 * It dims the page, rings one control at a time and explains it in a card that keyboard users can
 * drive: arrows move, Escape leaves, and focus stays in the card while it is open.
 */
export function GuidedTour() {
  const open = useTourOpen();
  const [step, setStep] = useState(0);
  const [box, setBox] = useState<Box | null>(null);
  const [cardH, setCardH] = useState(180);
  const card = useRef<HTMLDivElement>(null);
  const titleId = useId();
  const bodyId = useId();
  const total = t.steps.length;
  const current = t.steps[step] ?? t.steps[0];
  const last = step === total - 1;

  const finish = useCallback(() => {
    setStep(0);
    endTour();
  }, []);

  // Measure the target now and whenever the layout moves under it.
  useLayoutEffect(() => {
    if (!open) return;
    const update = () => {
      setBox(measure(findTarget(current.target)));
      if (card.current) setCardH(card.current.offsetHeight);
    };
    // Bring the target into view once per step; later scrolls only re-measure.
    findTarget(current.target)?.scrollIntoView({ block: 'nearest' });
    update();
    window.addEventListener('resize', update);
    window.addEventListener('scroll', update, true);
    return () => {
      window.removeEventListener('resize', update);
      window.removeEventListener('scroll', update, true);
    };
  }, [open, current.target]);

  // Focus the card on every step so screen readers announce it and keys reach it.
  useEffect(() => {
    if (open) card.current?.focus();
  }, [open, step]);

  if (!open) return null;

  const onKeyDown = (e: KeyboardEvent) => {
    if (e.key === 'Escape') {
      e.preventDefault();
      finish();
    } else if (e.key === 'ArrowRight' && !last) setStep((s) => s + 1);
    else if (e.key === 'ArrowLeft' && step > 0) setStep((s) => s - 1);
    else if (e.key === 'Tab' && card.current) {
      // Keep focus inside the card.
      const items = card.current.querySelectorAll<HTMLElement>('button');
      const first = items[0];
      const end = items[items.length - 1];
      if (!first || !end) return;
      if (e.shiftKey && document.activeElement === first) {
        e.preventDefault();
        end.focus();
      } else if (!e.shiftKey && document.activeElement === end) {
        e.preventDefault();
        first.focus();
      }
    }
  };

  const pos = cardPosition(box, cardH);

  return (
    <div className="fixed inset-0 z-[60]" onKeyDown={onKeyDown}>
      {/* Dimmed page; the ring's huge shadow does the dimming when there is a target. */}
      {box ? (
        <div
          aria-hidden
          className="tour-ring pointer-events-none fixed rounded-md border-2 border-accent"
          style={{
            top: box.top,
            left: box.left,
            width: box.width,
            height: box.height,
            boxShadow: '0 0 0 9999px var(--scrim)',
          }}
        />
      ) : (
        <div aria-hidden className="fixed inset-0 bg-scrim" />
      )}
      <div
        ref={card}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        aria-describedby={bodyId}
        tabIndex={-1}
        className="tour-card fixed flex flex-col gap-3 rounded-lg border border-line-strong bg-surface p-5 text-ink shadow-[var(--shadow-overlay)] outline-none"
        style={{ top: pos.top, left: pos.left, width: `min(${CARD_W}px, calc(100vw - 24px))` }}
      >
        <div className="flex items-center justify-between gap-3">
          <p className="text-xs font-medium tracking-wide text-accent-strong uppercase">
            {fmt(t.progress, { n: step + 1, total })}
          </p>
          <div aria-hidden className="flex gap-1">
            {t.steps.map((s, i) => (
              <span
                key={s.title}
                className={
                  i === step ? 'h-1.5 w-4 rounded-full bg-accent' : 'size-1.5 rounded-full bg-line-strong'
                }
              />
            ))}
          </div>
        </div>
        <div className="flex flex-col gap-1">
          <p id={titleId} className="font-display text-lg font-semibold">
            {current.title}
          </p>
          <p id={bodyId} className="text-sm text-ink-2">
            {current.body}
          </p>
        </div>
        {/* Wraps on a narrow phone rather than pushing the last button past the card's edge. On the
            last step Skip would do the same as the main button, so it goes. */}
        <div className="flex flex-wrap items-center justify-between gap-2 pt-1">
          {!last && (
            <Button variant="ghost" size="sm" onClick={finish}>
              {t.skip}
            </Button>
          )}
          <div className="ml-auto flex flex-wrap justify-end gap-2">
            {step > 0 && (
              <Button
                variant="secondary"
                size="sm"
                onClick={() => {
                  setStep((s) => s - 1);
                }}
              >
                {t.back}
              </Button>
            )}
            <Button
              variant="primary"
              size="sm"
              onClick={() => {
                if (last) finish();
                else setStep((s) => s + 1);
              }}
            >
              {last ? t.finish : t.next}
            </Button>
          </div>
        </div>
      </div>
    </div>
  );
}
