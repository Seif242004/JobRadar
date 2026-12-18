import { describe, expect, it } from 'vitest';
import { viewportLift } from './useViewportLift';

describe('viewportLift', () => {
  it('lifts the bar by the height of a browser toolbar drawn over the page', () => {
    expect(viewportLift(844, { height: 780, offsetTop: 0, scale: 1 })).toBe(64);
  });

  it('stays down when the visible area reaches the bottom', () => {
    expect(viewportLift(844, { height: 844, offsetTop: 0, scale: 1 })).toBe(0);
  });

  it('does not ride above the keyboard', () => {
    expect(viewportLift(844, { height: 500, offsetTop: 0, scale: 1 })).toBe(0);
  });

  it('leaves the bar to the page while the person is zoomed in', () => {
    expect(viewportLift(844, { height: 400, offsetTop: 200, scale: 2 })).toBe(0);
  });

  it('copes with no visual viewport', () => {
    expect(viewportLift(844, null)).toBe(0);
  });
});
