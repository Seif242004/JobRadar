import { useRef, useState, type PointerEvent, type ReactNode } from 'react';
import { Icon } from '@/components/ui/Icon';
import { buzz } from '@/lib/haptics';
import { cn } from '@/lib/cn';

/** How far, in px, a card has to travel before letting go acts. */
const ACT_AT = 96;

interface SwipeCardProps {
  children: ReactNode;
  /** Swipe right. */
  onSave: () => void;
  /** Swipe left. The card slides off before this runs. */
  onHide: () => void;
  saveLabel: string;
  hideLabel: string;
}

/**
 * Swipe a card right to save it, left to hide it, as in mail and dating apps. Only a finger starts
 * it, and only once the move is clearly sideways, so vertical scrolling is untouched. The same
 * actions are buttons on the card, so nothing here is the only way to do anything.
 */
export function SwipeCard({ children, onSave, onHide, saveLabel, hideLabel }: SwipeCardProps) {
  const [dx, setDx] = useState(0);
  const [dragging, setDragging] = useState(false);
  const start = useRef<{ x: number; y: number; id: number } | null>(null);
  const axis = useRef<'x' | 'y' | null>(null);
  const passed = useRef(false);
  // A swipe ends with a click on whatever was under the finger; that click must not open the job.
  const swallowClick = useRef(false);

  const onPointerDown = (e: PointerEvent<HTMLDivElement>) => {
    if (e.pointerType !== 'touch') return;
    start.current = { x: e.clientX, y: e.clientY, id: e.pointerId };
    axis.current = null;
    passed.current = false;
  };
  const onPointerMove = (e: PointerEvent<HTMLDivElement>) => {
    const s = start.current;
    if (s?.id !== e.pointerId) return;
    const mx = e.clientX - s.x;
    const my = e.clientY - s.y;
    if (axis.current === null) {
      if (Math.abs(mx) < 8 && Math.abs(my) < 8) return;
      axis.current = Math.abs(mx) > Math.abs(my) * 1.2 ? 'x' : 'y';
      if (axis.current === 'x') {
        e.currentTarget.setPointerCapture(e.pointerId);
        setDragging(true);
      }
    }
    if (axis.current !== 'x') return;
    // Past the action point the card slows down, so the edge is felt rather than seen.
    const over = Math.max(0, Math.abs(mx) - ACT_AT);
    const next = Math.sign(mx) * (Math.min(Math.abs(mx), ACT_AT) + over * 0.35);
    const nowPassed = Math.abs(next) >= ACT_AT;
    if (nowPassed !== passed.current) {
      passed.current = nowPassed;
      if (nowPassed) buzz(8);
    }
    setDx(next);
  };
  const finish = (cancelled: boolean) => {
    const wasX = axis.current === 'x';
    start.current = null;
    axis.current = null;
    setDragging(false);
    if (!wasX) return;
    swallowClick.current = true;
    window.setTimeout(() => {
      swallowClick.current = false;
    }, 350);
    if (!cancelled && dx >= ACT_AT) {
      setDx(0);
      onSave();
    } else if (!cancelled && dx <= -ACT_AT) {
      setDx(-window.innerWidth);
      window.setTimeout(onHide, 180);
    } else {
      setDx(0);
    }
  };

  const showing = dx > 0 ? 'save' : dx < 0 ? 'hide' : null;
  const armed = Math.abs(dx) >= ACT_AT;
  return (
    <div className="relative overflow-hidden">
      {showing && (
        <div
          aria-hidden
          className={cn(
            'absolute inset-0 flex items-center px-6 text-sm font-semibold transition-colors duration-[var(--duration-fast)]',
            showing === 'save' ? 'justify-start' : 'justify-end',
            armed
              ? showing === 'save'
                ? 'bg-accent text-accent-ink'
                : 'bg-ink text-canvas'
              : 'bg-raised text-ink-2',
          )}
        >
          <span className="flex items-center gap-2">
            <Icon name={showing === 'save' ? 'bookmark' : 'eyeOff'} size={20} />
            {showing === 'save' ? saveLabel : hideLabel}
          </span>
        </div>
      )}
      <div
        data-dragging={dragging}
        className="swipe-card relative bg-surface"
        style={dx ? { transform: `translateX(${dx}px)` } : undefined}
        onPointerDown={onPointerDown}
        onPointerMove={onPointerMove}
        onPointerUp={() => {
          finish(false);
        }}
        onPointerCancel={() => {
          finish(true);
        }}
        onClickCapture={(e) => {
          if (!swallowClick.current) return;
          e.preventDefault();
          e.stopPropagation();
        }}
      >
        {children}
      </div>
    </div>
  );
}
