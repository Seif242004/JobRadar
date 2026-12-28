import type { Sheet } from './layoutWord';
import { attr, kid, pt } from './wordStyles';

/** The paper, its margins and default tab stops. A4 with Word's own margins where the file is silent. */
export function layoutSheet(body: Element, settings: Document | null, app: Document | null): Sheet {
  const section = kid(body, 'sectPr');
  const size = kid(section, 'pgSz');
  const margin = kid(section, 'pgMar');
  const at = (name: string, or: number) => Math.abs(pt(attr(margin, name)) ?? or);
  return {
    width: pt(attr(size, 'w')) ?? 595.3,
    height: pt(attr(size, 'h')) ?? 841.9,
    top: at('top', 72),
    bottom: at('bottom', 72),
    left: at('left', 72),
    right: at('right', 72),
    header: at('header', 36),
    tab: Math.max(9, pt(attr(kid(settings?.documentElement, 'defaultTabStop'), 'val')) ?? 36),
    addSpaces: kid(kid(settings?.documentElement, 'compat'), 'doNotUseHTMLParagraphAutoSpacing') !== null,
    pages: Number(kid(app?.documentElement, 'Pages')?.textContent ?? 0) || 0,
  };
}
