import { createContext, useContext } from 'react';

export type ToastTone = 'info' | 'success' | 'error';

/** One button on a toast, such as Undo. Pressing it runs onClick and closes the toast. */
export interface ToastAction {
  label: string;
  onClick: () => void;
}

export interface ToastOptions {
  action?: ToastAction;
  /** How long the toast stays, in ms. Defaults: 4.5 s, or 8 s for errors. */
  durationMs?: number;
  /** Runs once the toast is gone without its action pressed: the point after which nothing can be undone. */
  onGone?: () => void;
}

export interface ToastApi {
  show: (message: string, tone?: ToastTone, options?: ToastOptions) => void;
}

export const ToastContext = createContext<ToastApi>({ show: () => undefined });

export const useToast = () => useContext(ToastContext);
