import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { TOUR_KEY } from '@/features/tour/tourStore';
import { landing as landingText } from '@/i18n/landing';
import { renderRoute, signInDemo } from './render';

describe('landing page', () => {
  it('greets a signed-out visitor at / with the hero and a way into each part', async () => {
    const user = userEvent.setup();
    const { router } = renderRoute('/');
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Catch new jobs while the ink is still wet.' }),
    ).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/start');
    expect(screen.getAllByRole('link', { name: 'Create an account' })[0]).toHaveAttribute('href', '/join');
    expect(screen.getByRole('link', { name: 'Sign in' })).toHaveAttribute('href', '/sign-in');
    expect(screen.getByRole('heading', { name: 'How it works' })).toBeInTheDocument();
    // The live site has no demo, so the closing block does not offer one.
    expect(screen.getByText(landingText.ctaLedeLive)).toBeInTheDocument();
    expect(screen.queryByText(/Open the demo/)).not.toBeInTheDocument();

    // Each part has its own entry; a guest goes through sign-in and comes back to it.
    await user.click(screen.getByRole('button', { name: /Open Matches$/ }));
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/sign-in');
    });
    expect(router.state.location.search).toContain('next=%2Fmatches');
  });

  it('offers a signed-in visitor their radar instead of sign-up', async () => {
    signInDemo();
    renderRoute('/start');
    expect(await screen.findAllByRole('link', { name: 'Open my radar' })).toHaveLength(2);
    expect(screen.queryByRole('link', { name: 'Create an account' })).not.toBeInTheDocument();
  });

  it('sends a signed-out visitor to the landing page after signing out', async () => {
    const user = userEvent.setup();
    signInDemo();
    const { router } = renderRoute('/');
    await screen.findByRole('heading', { name: 'Radar' });
    await user.click(await screen.findByRole('button', { name: 'Account and settings' }));
    await user.click(screen.getByRole('button', { name: 'Sign out' }));
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/start');
    });
  });
});

describe('guided tour', () => {
  it('walks a first-time visitor through the app and remembers when it is done', async () => {
    const user = userEvent.setup();
    localStorage.removeItem(TOUR_KEY);
    signInDemo();
    renderRoute('/');
    const tour = await screen.findByRole('dialog', { name: 'Welcome to JobRadar' });
    expect(within(tour).getByText('Step 1 of 8')).toBeInTheDocument();
    expect(tour).toHaveFocus();

    await user.click(within(tour).getByRole('button', { name: 'Next' }));
    expect(await screen.findByRole('dialog', { name: 'Radar: today at a glance' })).toBeInTheDocument();
    await user.keyboard('{ArrowRight}');
    expect(
      await screen.findByRole('dialog', { name: 'Matches: every job, filtered your way' }),
    ).toBeInTheDocument();
    await user.keyboard('{ArrowLeft}');
    expect(await screen.findByRole('dialog', { name: 'Radar: today at a glance' })).toBeInTheDocument();

    await user.keyboard('{Escape}');
    await waitFor(() => {
      expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    });
    expect(localStorage.getItem(TOUR_KEY)).toBe('done');
  });

  it('stays away for a returning visitor and can be restarted from Help', async () => {
    const user = userEvent.setup();
    signInDemo();
    renderRoute('/help');
    await screen.findByRole('heading', { name: 'How JobRadar works' });
    expect(screen.queryByRole('dialog', { name: 'Welcome to JobRadar' })).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Take the tour again' }));
    const tour = await screen.findByRole('dialog', { name: 'Welcome to JobRadar' });
    for (let i = 0; i < 7; i++) await user.click(within(tour).getByRole('button', { name: 'Next' }));
    await user.click(within(tour).getByRole('button', { name: 'Start using JobRadar' }));
    await waitFor(() => {
      expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    });
  });
});
