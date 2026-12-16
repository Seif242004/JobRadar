import { useCallback } from 'react';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';

/** How long the user has to press Undo before the change is sent. */
export const UNDO_WINDOW_MS = 6000;

export interface UndoableChange {
  /** What the toast says, such as "Draft discarded". */
  message: string;
  /** Show the change at once, usually by editing the query cache. */
  apply: () => void;
  /** Put things back as they were. Runs on Undo. */
  revert: () => void;
  /** Send the change to the server. Runs once the undo window has passed. */
  commit: () => void;
}

/**
 * Removing things is undoable rather than confirmed (Nielsen #3, user control and freedom): the item
 * disappears at once, a toast offers Undo, and the request only goes out when the window closes.
 * Closing the tab inside the window keeps the item, which is the safe way round.
 */
export function useUndoable() {
  const toast = useToast();
  return useCallback(
    ({ message, apply, revert, commit }: UndoableChange) => {
      apply();
      let undone = false;
      const timer = window.setTimeout(() => {
        if (!undone) commit();
      }, UNDO_WINDOW_MS);
      toast.show(message, 'info', {
        durationMs: UNDO_WINDOW_MS,
        action: {
          label: en.app.undo,
          onClick: () => {
            undone = true;
            window.clearTimeout(timer);
            revert();
          },
        },
      });
    },
    [toast],
  );
}

/** Puts an item back where it was, unless it is already there (a refetch may have restored it). */
export function putBack<T extends { id: string }>(list: T[] | undefined, item: T, at: number): T[] {
  const rest = (list ?? []).filter((x) => x.id !== item.id);
  const i = Math.max(0, Math.min(at, rest.length));
  return [...rest.slice(0, i), item, ...rest.slice(i)];
}
