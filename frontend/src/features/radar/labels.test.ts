import { describe, expect, it } from 'vitest';
import { placeTags, tagWidth, type TagDot } from './labels';

const SIZE = 300;
const CENTRE = 30;

const overlaps = (a: { left: number; top: number; w: number; h: number }, b: typeof a) =>
  a.left < b.left + b.w && b.left < a.left + a.w && a.top < b.top + b.h && b.top < a.top + a.h;

describe('placeTags', () => {
  it('keeps a tag off the count in the middle even when the dot sits just beside it', () => {
    // A dot just left of the centre: a tag on its right would cover the count.
    const dots: TagDot[] = [{ id: 'a', x: 115, y: 150, r: 6 }];
    const [tag] = placeTags(dots, [{ id: 'a', width: 90, height: 22 }], SIZE, CENTRE);
    expect(tag?.side).toBe('left');
  });

  it('keeps every tag inside the scope', () => {
    const dots: TagDot[] = [{ id: 'a', x: 290, y: 150, r: 6 }];
    const [tag] = placeTags(dots, [{ id: 'a', width: 100, height: 22 }], SIZE, CENTRE);
    expect(tag).toBeDefined();
    expect(tag?.left ?? -1).toBeGreaterThanOrEqual(0);
    expect((tag?.left ?? SIZE) + 100).toBeLessThanOrEqual(SIZE);
  });

  it('never lays two tags over each other', () => {
    const dots: TagDot[] = [
      { id: 'a', x: 60, y: 60, r: 6 },
      { id: 'b', x: 60, y: 80, r: 6 },
      { id: 'c', x: 240, y: 230, r: 6 },
    ];
    const req = dots.map((d) => ({ id: d.id, width: tagWidth('Nilewave Paym… · 94%'), height: 22 }));
    const placed = placeTags(dots, req, SIZE, CENTRE);
    const w = req[0]?.width ?? 0;
    const boxes = placed.map((p) => ({ left: p.left, top: p.top, w, h: 22 }));
    for (let i = 0; i < boxes.length; i++) {
      for (let j = i + 1; j < boxes.length; j++)
        expect(overlaps(boxes[i] ?? boxes[0]!, boxes[j] ?? boxes[0]!)).toBe(false);
    }
  });

  it('drops a weaker tag that has nowhere to go but always places a required one', () => {
    // Two dots on top of each other in a tiny scope: the second tag has no clear spot.
    const dots: TagDot[] = [
      { id: 'a', x: 50, y: 50, r: 6 },
      { id: 'b', x: 50, y: 50, r: 6 },
    ];
    const placed = placeTags(
      dots,
      [
        { id: 'a', width: 40, height: 20, required: true },
        { id: 'b', width: 40, height: 20 },
      ],
      100,
      10,
    );
    expect(placed.map((p) => p.id)).toContain('a');
  });

  it('keeps even a required tag inside the scope when no spot is clear', () => {
    const dots: TagDot[] = [{ id: 'a', x: 95, y: 50, r: 6 }];
    const [tag] = placeTags(dots, [{ id: 'a', width: 80, height: 20, required: true }], 100, 10);
    expect(tag?.left ?? -1).toBeGreaterThanOrEqual(0);
    expect((tag?.left ?? 100) + 80).toBeLessThanOrEqual(100);
  });
});
