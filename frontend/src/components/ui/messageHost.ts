/**
 * Where messages are drawn. A modal window covers everything outside it and makes it dead to taps, messages
 * included: "Copied" used to show behind the window that said it. So while a window is open, the box that
 * holds the messages sits inside it.
 */
const windows: HTMLElement[] = [];
let box: HTMLElement | null = null;

function place() {
  (windows.at(-1) ?? document.body).append(...(box ? [box] : []));
}

/** Messages go in this window until the returned function is called. */
export function hostMessages(window: HTMLElement): () => void {
  windows.push(window);
  place();
  return () => {
    windows.splice(windows.lastIndexOf(window), 1);
    place();
  };
}

/** The box itself; one node that moves, so a message keeps its clock and its Undo. */
export function messageBox(): HTMLElement {
  box ??= document.createElement('div');
  if (!box.isConnected) place();
  return box;
}
