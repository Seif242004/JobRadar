/**
 * Where the name tags go on the radar. Pure pixel geometry, so it can be tested without a browser.
 *
 * Each tag tries spots around its dot (beside it, then above or below it) and takes the first that
 * stays inside the disc's box, clear of the count in the middle, of every dot and of the tags
 * already placed. Tags are placed strongest first, so when space runs out it is a weaker job that
 * goes without a tag, never the picked one.
 */

export interface TagDot {
  id: string;
  /** Dot centre in pixels from the top left of the scope. */
  x: number;
  y: number;
  /** Dot radius in pixels. */
  r: number;
}

export interface TagRequest {
  id: string;
  /** Tag size in pixels. */
  width: number;
  height: number;
  /** Placed even when every spot overlaps something (the least crowded spot is used). */
  required?: boolean;
}

export interface PlacedTag {
  id: string;
  left: number;
  top: number;
  side: Side;
}

type Side = 'right' | 'left' | 'above' | 'below' | 'above-start' | 'above-end' | 'below-start' | 'below-end';
/** Beside the dot first, then centred above or below it, then above or below running off to one side. */
const SIDES: Side[] = [
  'right',
  'left',
  'above',
  'below',
  'above-end',
  'above-start',
  'below-end',
  'below-start',
];

interface Box {
  left: number;
  top: number;
  right: number;
  bottom: number;
}

/** Gap between a dot and its tag, in pixels. */
const GAP = 6;
/** Room kept around dots and tags, in pixels. */
const PAD = 3;

let measure: CanvasRenderingContext2D | null | undefined;

/**
 * Width in pixels of a tag holding this text, padding and border included: measured with a canvas
 * in the page's own font where there is one, else estimated from the character count.
 */
export function tagWidth(text: string, fontPx = 11.5): number {
  if (measure === undefined) {
    try {
      measure = typeof document !== 'undefined' ? document.createElement('canvas').getContext('2d') : null;
    } catch {
      measure = null;
    }
  }
  if (measure) {
    const family = typeof document !== 'undefined' ? getComputedStyle(document.body).fontFamily : '';
    measure.font = `600 ${fontPx}px ${family || 'sans-serif'}`;
    const w = measure.measureText(text).width;
    if (w > 0) return Math.ceil(w + 18);
  }
  return Math.ceil(text.length * fontPx * 0.55 + 18);
}

function candidate(dot: TagDot, w: number, h: number, side: Side): Box {
  const off = dot.r + GAP;
  switch (side) {
    case 'right':
      return box(dot.x + off, dot.y - h / 2, w, h);
    case 'left':
      return box(dot.x - off - w, dot.y - h / 2, w, h);
    case 'above':
      return box(dot.x - w / 2, dot.y - off - h, w, h);
    case 'below':
      return box(dot.x - w / 2, dot.y + off, w, h);
    // "start" runs to the right from the dot, "end" ends at the dot and runs to the left.
    case 'above-start':
      return box(dot.x - dot.r, dot.y - off - h, w, h);
    case 'above-end':
      return box(dot.x + dot.r - w, dot.y - off - h, w, h);
    case 'below-start':
      return box(dot.x - dot.r, dot.y + off, w, h);
    case 'below-end':
      return box(dot.x + dot.r - w, dot.y + off, w, h);
  }
}

function box(left: number, top: number, w: number, h: number): Box {
  return { left, top, right: left + w, bottom: top + h };
}

function boxArea(a: Box, b: Box): number {
  const w = Math.min(a.right, b.right) - Math.max(a.left, b.left);
  const h = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top);
  return w > 0 && h > 0 ? w * h : 0;
}

/** Rough overlap of a box and a circle: zero when apart, else the square around the circle's overlap. */
function circleArea(b: Box, cx: number, cy: number, r: number): number {
  const nx = Math.max(b.left, Math.min(cx, b.right));
  const ny = Math.max(b.top, Math.min(cy, b.bottom));
  const d = Math.hypot(cx - nx, cy - ny);
  return d >= r ? 0 : (r - d) * (r - d) * 4;
}

/**
 * @param size the scope's width and height in pixels (it is square)
 * @param centreR radius in pixels of the count in the middle, which tags must keep clear
 */
export function placeTags(dots: TagDot[], tags: TagRequest[], size: number, centreR: number): PlacedTag[] {
  const placed: (PlacedTag & { box: Box })[] = [];
  const c = size / 2;
  for (const tag of tags) {
    const dot = dots.find((d) => d.id === tag.id);
    if (!dot) continue;
    let best: { side: Side; box: Box; cost: number } | null = null;
    for (const side of SIDES) {
      // Slide each spot back inside the scope first: a tag cut off at the edge is never an option.
      const raw = candidate(dot, tag.width, tag.height, side);
      const left = Math.min(Math.max(0, raw.left), Math.max(0, size - tag.width));
      const top = Math.min(Math.max(0, raw.top), Math.max(0, size - tag.height));
      const b = box(left, top, tag.width, tag.height);
      let cost = circleArea(b, c, c, centreR + PAD) * 4;
      for (const d of dots) cost += circleArea(b, d.x, d.y, d.r + PAD) * (d.id === dot.id ? 4 : 2);
      for (const p of placed) {
        cost +=
          boxArea(b, {
            left: p.box.left - PAD,
            top: p.box.top - PAD,
            right: p.box.right + PAD,
            bottom: p.box.bottom + PAD,
          }) * 3;
      }
      if (best === null || cost < best.cost) best = { side, box: b, cost };
      if (cost === 0) break;
    }
    if (best && (best.cost === 0 || tag.required)) {
      placed.push({ id: tag.id, left: best.box.left, top: best.box.top, side: best.side, box: best.box });
    }
  }
  return placed.map(({ id, left, top, side }) => ({ id, left, top, side }));
}
