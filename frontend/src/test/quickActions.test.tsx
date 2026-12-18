import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { db } from '@/mocks/db';
import { renderRoute, signInDemo } from './render';

/** The first job card in the open tab, and its title. */
async function firstCard() {
  const panel = await screen.findByRole('tabpanel');
  const links = await within(panel).findAllByRole('link');
  const link = links[0]!;
  const card = link.closest('li');
  if (!card) throw new Error('no card around the link');
  return { panel, card, title: link.textContent, href: link.getAttribute('href') ?? '' };
}

describe('quick actions on match cards', () => {
  it('saves a job from its card and lists it under Saved', async () => {
    signInDemo();
    db.feedback.clear();
    const user = userEvent.setup();
    renderRoute('/matches?band=ALL');
    const { card, title } = await firstCard();
    const save = within(card).getByRole('button', { name: `Save ${title}` });
    expect(save).toHaveAttribute('aria-pressed', 'false');

    await user.click(save);
    expect(save).toHaveAttribute('aria-pressed', 'true');
    expect(await screen.findByText('Saved. Find it under the Saved tab.')).toBeInTheDocument();
    expect([...db.feedback.values()]).toContain('SAVED');

    await user.click(screen.getByRole('tab', { name: /Saved/ }));
    const panel = await screen.findByRole('tabpanel');
    expect(await within(panel).findByRole('link', { name: title })).toBeInTheDocument();
    await waitFor(() => {
      expect(within(panel).getAllByRole('link')).toHaveLength(1);
    });
  });

  it('hides a job at once and Undo puts it back before anything is sent', async () => {
    signInDemo();
    db.feedback.clear();
    const user = userEvent.setup();
    renderRoute('/matches?band=ALL');
    const { panel, card, title, href } = await firstCard();
    const shown = () =>
      within(panel)
        .queryAllByRole('link')
        .some((l) => l.getAttribute('href') === href);

    await user.click(within(card).getByRole('button', { name: `Hide ${title}` }));
    await waitFor(() => {
      expect(shown()).toBe(false);
    });
    await user.click(screen.getByRole('button', { name: 'Undo' }));
    await waitFor(() => {
      expect(shown()).toBe(true);
    });
    expect(db.feedback.size).toBe(0);
  });

  it('explains how to fill an empty Saved tab', async () => {
    signInDemo();
    db.feedback.clear();
    const user = userEvent.setup();
    const { router } = renderRoute('/matches?band=SAVED');
    expect(await screen.findByText(/Nothing saved yet/)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Browse top matches' }));
    await waitFor(() => {
      expect(router.state.location.search).toContain('band=TOP');
    });
  });
});
