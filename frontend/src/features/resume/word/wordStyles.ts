import type { TextStyle } from '../page/model';

/** What Word says about a paragraph and its letters, once styles, lists and direct settings are combined. */

const all = (el: Element | null | undefined) => (el ? Array.from(el.children) : []);
export const kids = (el: Element | null | undefined, name: string) =>
  all(el).filter((c) => c.localName === name);
export const kid = (el: Element | null | undefined, name: string) =>
  all(el).find((c) => c.localName === name) ?? null;
/** An attribute whatever prefix the file gives its namespace. */
export const attr = (el: Element | null | undefined, name: string) =>
  (el ? Array.from(el.attributes) : []).find((a) => a.localName === name)?.value ?? null;
const valOf = (el: Element | null | undefined) => attr(el, 'val');
/** Twentieths of a point, Word's unit, in points. */
export const pt = (v: string | null | undefined) => {
  const n = Number(v);
  return v === null || v === undefined || v === '' || !Number.isFinite(n) ? undefined : n / 20;
};
const isOn = (el: Element | null) =>
  el ? !['0', 'false', 'off', 'none'].includes(valOf(el) ?? 'true') : undefined;

export interface RunLook {
  font?: string;
  size?: number;
  bold?: boolean;
  italic?: boolean;
  color?: string;
  caps?: boolean;
  underline?: boolean;
  hidden?: boolean;
  raise?: 'superscript' | 'subscript' | undefined;
}

export interface Tab {
  at: number;
  kind: 'left' | 'right' | 'center';
  clear?: boolean;
}

export interface Edge {
  width: number;
  space: number;
  color: string;
}

export interface ParaLook {
  align?: 'left' | 'center' | 'right' | 'justify';
  left?: number;
  right?: number;
  /** Before the left indent when negative. */
  first?: number;
  before?: number;
  after?: number;
  line?: number;
  rule?: 'auto' | 'exact' | 'atLeast';
  snug?: boolean;
  tabs?: Tab[];
  top?: Edge | null;
  bottom?: Edge | null;
  list?: { id: string; level: number };
}

const merge = <T extends object>(a: T, b: T): T => {
  const out = { ...a };
  for (const [k, v] of Object.entries(b)) if (v !== undefined) (out as Record<string, unknown>)[k] = v;
  return out;
};

const hex = (v: string | null) => (v && /^[0-9a-f]{6}$/i.test(v) ? `#${v.toLowerCase()}` : undefined);

export function edgeOf(el: Element | null): Edge | null | undefined {
  if (!el) return undefined;
  if (['nil', 'none'].includes(valOf(el) ?? '')) return null;
  return {
    width: Math.max(0.25, Number(attr(el, 'sz') ?? 4) / 8),
    space: Number(attr(el, 'space') ?? 0),
    color: hex(attr(el, 'color')) ?? '#000000',
  };
}

const ALIGN: Record<string, ParaLook['align']> = {
  center: 'center',
  right: 'right',
  end: 'right',
  both: 'justify',
  distribute: 'justify',
  left: 'left',
  start: 'left',
};

function paraOf(pPr: Element | null): ParaLook {
  if (!pPr) return {};
  const ind = kid(pPr, 'ind');
  const spacing = kid(pPr, 'spacing');
  const num = kid(pPr, 'numPr');
  const borders = kid(pPr, 'pBdr');
  const hanging = pt(attr(ind, 'hanging'));
  const rule = attr(spacing, 'lineRule');
  const id = valOf(kid(num, 'numId'));
  const out: ParaLook = {
    align: ALIGN[valOf(kid(pPr, 'jc')) ?? ''],
    left: pt(attr(ind, 'left') ?? attr(ind, 'start')),
    right: pt(attr(ind, 'right') ?? attr(ind, 'end')),
    first: hanging !== undefined ? -hanging : pt(attr(ind, 'firstLine')),
    // Word's automatic spacing, from pasted web pages, is one line of 14 points.
    before: isOnText(attr(spacing, 'beforeAutospacing')) ? 14 : pt(attr(spacing, 'before')),
    after: isOnText(attr(spacing, 'afterAutospacing')) ? 14 : pt(attr(spacing, 'after')),
    line: pt(attr(spacing, 'line')),
    rule: attr(spacing, 'line') === null ? undefined : rule === 'exact' || rule === 'atLeast' ? rule : 'auto',
    snug: isOn(kid(pPr, 'contextualSpacing')),
    tabs: kid(pPr, 'tabs')
      ? kids(kid(pPr, 'tabs'), 'tab').map((t) => {
          const kind = valOf(t);
          return {
            at: pt(attr(t, 'pos')) ?? 0,
            kind: kind === 'right' || kind === 'end' ? 'right' : kind === 'center' ? 'center' : 'left',
            clear: kind === 'clear',
          };
        })
      : undefined,
    top: edgeOf(kid(borders, 'top')),
    bottom: edgeOf(kid(borders, 'bottom')),
    list: id ? { id, level: Number(valOf(kid(num, 'ilvl')) ?? 0) } : undefined,
  };
  return merge({}, out);
}
const isOnText = (v: string | null) => v === '1' || v === 'true' || v === 'on';

const over = (a: ParaLook, b: ParaLook): ParaLook => ({
  ...merge(a, b),
  // Tab stops add up through the styles; a later one can take an earlier one away.
  tabs: [
    ...(a.tabs ?? []).filter((t) => !b.tabs?.some((u) => Math.abs(u.at - t.at) < 0.5)),
    ...(b.tabs ?? []),
  ],
});

export interface Level {
  look: ParaLook;
  run: RunLook;
  format: string;
  text: string;
  start: number;
  suffix: string;
}

const SERIF =
  /times|cambria|caladea|georgia|gelasio|garamond|serif|roman|antiqua|palatino|century|baskerville|minion|book|didot|bodoni|cmu|constantia/i;
const PALE = 0.8;
const luminance = (c: string) => {
  const [r = 0, g = 0, b = 0] = [1, 3, 5].map((i) => parseInt(c.slice(i, i + 2), 16) / 255);
  return r * 0.3 + g * 0.59 + b * 0.11;
};

export function textStyle(look: RunLook): TextStyle {
  const font = look.font ?? 'Times New Roman';
  const color = look.color ?? '#000000';
  return {
    font,
    bold: look.bold ?? false,
    italic: look.italic ?? false,
    serif: SERIF.test(font) && !/sans/i.test(font),
    size: look.size ?? 10,
    // White letters stood on a coloured panel, which is not drawn.
    color: luminance(color) > PALE ? '#000000' : color,
  };
}

/** The styles, lists and theme of a Word file. */
export class WordStyles {
  private readonly styles = new Map<string, Element>();
  private readonly base: { para: ParaLook; run: RunLook };
  private readonly normal: string | null;
  private readonly levels = new Map<string, Level[]>();
  private readonly fonts: { major: string | undefined; minor: string | undefined };

  constructor(styles: Document | null, numbering: Document | null, theme: Document | null) {
    const scheme = theme?.getElementsByTagNameNS('*', 'fontScheme')[0];
    const face = (name: string) => attr(kid(kid(scheme, name), 'latin'), 'typeface') ?? undefined;
    this.fonts = { major: face('majorFont'), minor: face('minorFont') };
    const root = styles?.documentElement;
    let normal: string | null = null;
    for (const s of kids(root, 'style')) {
      const id = attr(s, 'styleId');
      if (!id) continue;
      this.styles.set(id, s);
      if (attr(s, 'type') === 'paragraph' && isOnText(attr(s, 'default'))) normal = id;
    }
    this.normal = normal;
    const defaults = kid(root, 'docDefaults');
    this.base = {
      para: paraOf(kid(kid(defaults, 'pPrDefault'), 'pPr')),
      run: this.runOf(kid(kid(defaults, 'rPrDefault'), 'rPr')),
    };
    this.readLists(numbering);
  }

  private readListLevel(lvl: Element): Level {
    return {
      look: paraOf(kid(lvl, 'pPr')),
      run: this.runOf(kid(lvl, 'rPr')),
      format: valOf(kid(lvl, 'numFmt')) ?? 'decimal',
      text: valOf(kid(lvl, 'lvlText')) ?? '',
      start: Number(valOf(kid(lvl, 'start')) ?? 1),
      suffix: valOf(kid(lvl, 'suff')) ?? 'tab',
    };
  }

  private readLists(numbering: Document | null) {
    const root = numbering?.documentElement;
    const shapes = new Map<string, Level[]>();
    for (const a of kids(root, 'abstractNum')) {
      const levels: Level[] = [];
      for (const lvl of kids(a, 'lvl')) levels[Number(attr(lvl, 'ilvl') ?? 0)] = this.readListLevel(lvl);
      shapes.set(attr(a, 'abstractNumId') ?? '', levels);
    }
    for (const n of kids(root, 'num')) {
      const levels = [...(shapes.get(valOf(kid(n, 'abstractNumId')) ?? '') ?? [])];
      for (const o of kids(n, 'lvlOverride')) {
        const lvl = kid(o, 'lvl');
        if (lvl) levels[Number(attr(o, 'ilvl') ?? 0)] = this.readListLevel(lvl);
      }
      this.levels.set(attr(n, 'numId') ?? '', levels);
    }
  }

  private runOf(rPr: Element | null): RunLook {
    if (!rPr) return {};
    const fonts = kid(rPr, 'rFonts');
    const themed = attr(fonts, 'asciiTheme') ?? attr(fonts, 'hAnsiTheme');
    const size = Number(valOf(kid(rPr, 'sz')));
    const raise = valOf(kid(rPr, 'vertAlign'));
    return merge({}, {
      font:
        (themed ? (themed.startsWith('major') ? this.fonts.major : this.fonts.minor) : undefined) ??
        attr(fonts, 'ascii') ??
        attr(fonts, 'hAnsi') ??
        undefined,
      size: kid(rPr, 'sz') && Number.isFinite(size) ? size / 2 : undefined,
      bold: isOn(kid(rPr, 'b')),
      italic: isOn(kid(rPr, 'i')),
      color: valOf(kid(rPr, 'color')) === 'auto' ? '#000000' : hex(valOf(kid(rPr, 'color'))),
      caps: isOn(kid(rPr, 'caps')) === true ? true : (isOn(kid(rPr, 'smallCaps')) ?? isOn(kid(rPr, 'caps'))),
      underline: isOn(kid(rPr, 'u')),
      hidden: isOn(kid(rPr, 'vanish')),
      raise: raise === 'superscript' || raise === 'subscript' ? raise : undefined,
    } satisfies { [K in keyof RunLook]: RunLook[K] | undefined } as RunLook);
  }

  /** A style and those it builds on, the plainest first. */
  private chain(id: string | null): Element[] {
    const out: Element[] = [];
    for (let s = id; s && out.length < 12;) {
      const el = this.styles.get(s);
      if (!el || out.includes(el)) break;
      out.unshift(el);
      s = valOf(kid(el, 'basedOn'));
    }
    return out;
  }

  /** How a paragraph is set, its list level, and the look its letters start from. */
  para(p: Element): { look: ParaLook; run: RunLook; mark: RunLook; style: string; level: Level | null } {
    const pPr = kid(p, 'pPr');
    const style = valOf(kid(pPr, 'pStyle')) ?? this.normal ?? '';
    const chain = this.chain(this.styles.has(style) ? style : this.normal);
    let look = this.base.para;
    let run = this.base.run;
    for (const s of chain) {
      look = over(look, paraOf(kid(s, 'pPr')));
      run = merge(run, this.runOf(kid(s, 'rPr')));
    }
    const direct = paraOf(pPr);
    const list = direct.list ?? look.list;
    const level = list ? (this.levels.get(list.id)?.[list.level] ?? null) : null;
    if (level) {
      const { left, right, first, tabs } = level.look;
      // A list set on the paragraph beats its style's indent; one that is part of the style does not.
      const own = direct.list ? {} : { left: look.left, first: look.first };
      look = over(over(look, { left, right, first, tabs }), own);
    }
    return {
      look: over(look, direct),
      run,
      mark: merge(run, this.runOf(kid(pPr, 'rPr'))),
      style,
      level,
    };
  }

  run(base: RunLook, rPr: Element | null): RunLook {
    let look = base;
    for (const s of this.chain(valOf(kid(rPr, 'rStyle')))) look = merge(look, this.runOf(kid(s, 'rPr')));
    return merge(look, this.runOf(rPr));
  }

  mark(base: RunLook, level: Level): RunLook {
    return merge(base, level.run);
  }
}
