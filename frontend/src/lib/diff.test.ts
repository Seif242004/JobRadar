import { describe, expect, it } from 'vitest';
import { diffWords, markTerms, newNumbers, tokenize } from './diff';

const join = (segs: { op: string; text: string }[], keep: string[]) =>
  segs
    .filter((s) => keep.includes(s.op))
    .map((s) => s.text)
    .join('');

describe('diffWords', () => {
  it('reproduces both texts exactly from its segments', () => {
    const before = 'Built REST endpoints in Spring Boot for booking.';
    const after = 'Built and tested REST endpoints in Spring Boot for train booking.';
    const segs = diffWords(before, after);
    expect(join(segs, ['same', 'del'])).toBe(before);
    expect(join(segs, ['same', 'add'])).toBe(after);
  });

  it('marks only the changed words', () => {
    const segs = diffWords('a quick fox', 'a slow fox');
    expect(segs).toEqual([
      { op: 'same', text: 'a ' },
      { op: 'del', text: 'quick' },
      { op: 'add', text: 'slow' },
      { op: 'same', text: ' fox' },
    ]);
  });

  it('handles empty inputs', () => {
    expect(diffWords('', 'new text')).toEqual([{ op: 'add', text: 'new text' }]);
    expect(diffWords('old', '')).toEqual([{ op: 'del', text: 'old' }]);
    expect(tokenize('')).toEqual([]);
  });
});

describe('newNumbers', () => {
  it('finds numbers the original did not contain', () => {
    expect(
      newNumbers(
        'Cut latency from 1.2 s to 180 ms',
        'Cut latency by 85% from 1.2 s to 180 ms for 10 services',
      ),
    ).toEqual(['85%', '10']);
  });
});

describe('markTerms', () => {
  it('marks flagged terms case-insensitively and keeps the rest', () => {
    expect(markTerms('on Kafka and kubernetes', ['Kubernetes'])).toEqual([
      { text: 'on Kafka and ', flagged: false },
      { text: 'kubernetes', flagged: true },
    ]);
  });

  it('escapes regex characters in terms', () => {
    expect(markTerms('raised it by 12%.', ['12%'])).toEqual([
      { text: 'raised it by ', flagged: false },
      { text: '12%', flagged: true },
      { text: '.', flagged: false },
    ]);
  });
});
