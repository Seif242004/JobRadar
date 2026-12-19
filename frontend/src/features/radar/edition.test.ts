import { describe, expect, it } from 'vitest';
import { editionOf } from './edition';

describe('editionOf', () => {
  it.each([
    [5, 'morning'],
    [10, 'morning'],
    [12, 'afternoon'],
    [16, 'afternoon'],
    [17, 'evening'],
    [21, 'evening'],
    [22, 'night'],
    [0, 'night'],
    [4, 'night'],
  ])('hour %i reads as the %s edition', (hour, edition) => {
    expect(editionOf(hour)).toBe(edition);
  });
});
