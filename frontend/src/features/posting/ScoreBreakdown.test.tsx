import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import type { MatchDetail } from '@/api/matching';
import { ScoreBreakdown } from './ScoreBreakdown';

describe('ScoreBreakdown', () => {
  it('names a signal that did not run the way its bar would, not by its internal key', () => {
    const match = {
      fitScore: 61.5,
      explanation: {
        signals: { embedding: 64.6, ranker: 55.3, llm: null },
        weights: { embedding: 0.67, ranker: 0.33, llm: 0 },
        degraded: ['llm:mock'],
        bestBullets: [],
      },
    } as unknown as MatchDetail;

    render(<ScoreBreakdown match={match} />);

    expect(
      screen.getByText(/Not everything could be scored yet \(AI read of the posting\)/),
    ).toBeInTheDocument();
    expect(screen.queryByText(/\(llm\)/)).not.toBeInTheDocument();
  });
});
