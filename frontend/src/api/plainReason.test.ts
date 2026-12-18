import { describe, expect, it } from 'vitest';
import { matchesPage, plainReason } from './matching';

describe('plainReason', () => {
  it('turns the old ranker phrase into plain words', () => {
    expect(plainReason('Embedding match with 5 profile bullets')).toBe('Close to 5 lines in your CV');
    expect(plainReason('Embedding match with 1 profile bullet')).toBe('Close to 1 line in your CV');
    expect(plainReason('Embedding match with 0 profile bullets')).toBe('Close to the skills in your CV');
  });

  it('leaves every other reason as it is', () => {
    expect(plainReason('Strong Java and Spring match')).toBe('Strong Java and Spring match');
    expect(plainReason(null)).toBeNull();
    expect(plainReason(undefined)).toBeUndefined();
  });

  it('is applied when a page of matches is read', () => {
    const page = matchesPage.parse({
      items: [
        {
          postingId: 'p1',
          title: 'Backend Engineer',
          band: 'HOT',
          priority: 1,
          ageMinutes: 60,
          reason: 'Embedding match with 3 profile bullets',
        },
      ],
      nextCursor: null,
    });
    expect(page.items[0]?.reason).toBe('Close to 3 lines in your CV');
  });
});
