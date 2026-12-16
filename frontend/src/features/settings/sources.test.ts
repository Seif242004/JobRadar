import { describe, expect, it } from 'vitest';
import { formatSchedule, sourceName } from './sources';

describe('source labels', () => {
  it('reads a source key as its brand and its search', () => {
    expect(sourceName('wuzzuf:egypt-tech')).toBe('Wuzzuf · egypt-tech');
    expect(sourceName('remotive')).toBe('Remotive');
  });

  it('turns ISO schedules into words and leaves anything else alone', () => {
    expect(formatSchedule('PT3H')).toBe('3 hours');
    expect(formatSchedule('P1D')).toBe('1 day');
    expect(formatSchedule('PT1H30M')).toBe('1 hour 30 minutes');
    expect(formatSchedule('0 */5 * * * *')).toBe('0 */5 * * * *');
  });
});
