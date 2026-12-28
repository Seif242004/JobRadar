import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { db } from '@/mocks/db';
import { seedSuggestions } from '@/mocks/seed';
import { renderWithProviders, signInDemo } from '@/test/render';
import { SuggestionDiff } from './SuggestionDiff';
import { SuggestionCard } from './SuggestionCard';

const flagged = seedSuggestions()[1]!; // adds "3" and "Kubernetes"
const plain = seedSuggestions()[0]!;

describe('SuggestionDiff', () => {
  it('strikes removed words, highlights added ones and marks flagged terms', () => {
    renderWithProviders(<SuggestionDiff suggestion={flagged} />);
    const diff = screen.getByTestId('suggestion-diff');
    expect(diff.textContent).not.toBe('');
    const added = [...diff.querySelectorAll('ins')].map((n) => n.textContent).join('|');
    expect(added).toContain('Kubernetes');
    const marks = [...diff.querySelectorAll('mark[data-flagged="true"]')].map((n) => n.textContent);
    expect(marks).toEqual(expect.arrayContaining(['3', 'Kubernetes']));
    // Unchanged words are neither inserted nor deleted.
    expect([...diff.querySelectorAll('del, ins')].map((n) => n.textContent).join(' ')).not.toContain(
      'transactional',
    );
  });

  it('shows a line that changed a lot on its own, with the old one under it', () => {
    const s = {
      ...plain,
      originalText: 'Compared the result with 6 peers and wrote a two-page note that explained the gap.',
      proposedText: 'Compared the result with 6 peers and explained the 12% gap in a two-page note.',
    };
    renderWithProviders(<SuggestionDiff suggestion={s} />);
    const [now, was] = screen.getByTestId('suggestion-diff').querySelectorAll('p');
    expect(now?.textContent).toBe(s.proposedText);
    expect(was?.textContent).toContain(s.originalText);
  });

  it('renders no marks for a suggestion without flags', () => {
    renderWithProviders(<SuggestionDiff suggestion={plain} />);
    expect(screen.getByTestId('suggestion-diff').querySelector('mark')).toBeNull();
  });
});

describe('SuggestionCard', () => {
  it('requires an explicit acknowledgement before accepting a flagged rewrite', async () => {
    signInDemo();
    const user = userEvent.setup();
    renderWithProviders(<SuggestionCard suggestion={flagged} />);
    const card = screen.getByRole('article');
    expect(within(card).getByText(/New skill: Kubernetes/i)).toBeInTheDocument();
    const accept = within(card).getByRole('button', { name: 'Accept' });
    expect(accept).toBeDisabled();

    await user.click(within(card).getByRole('checkbox', { name: /I confirm the flagged details/ }));
    expect(accept).toBeEnabled();
    await user.click(accept);
    await waitFor(() => {
      expect(db.suggestions.find((s) => s.id === flagged.id)?.status).toBe('ACCEPTED');
    });
  });

  it('lets an unflagged rewrite be accepted directly', () => {
    signInDemo();
    renderWithProviders(<SuggestionCard suggestion={plain} />);
    expect(screen.queryByRole('checkbox')).toBeNull();
    expect(screen.getByRole('button', { name: 'Accept' })).toBeEnabled();
  });
});
