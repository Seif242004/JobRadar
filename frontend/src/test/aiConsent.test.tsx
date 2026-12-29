import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it } from 'vitest';
import { DEMO_USER_ID, profileFor } from '@/mocks/db';
import { renderRoute, signInDemo } from './render';

const prefs = () => profileFor(DEMO_USER_ID).preferences;

/** Nothing of a CV goes to the AI before the person says yes, and they are told who gets what. */
describe('asking before the AI reads a CV', () => {
  beforeEach(() => {
    localStorage.clear();
    signInDemo();
    prefs().aiConsent = false;
  });

  it('asks above the matches, names NVIDIA, and saves a yes', async () => {
    renderRoute('/matches');
    const user = userEvent.setup();
    expect(await screen.findByRole('heading', { name: 'May the AI read your CV?' })).toBeInTheDocument();
    expect(screen.getByText(/would go to an AI model run by NVIDIA/)).toHaveTextContent(
      'NVIDIA logs what it receives',
    );

    await user.click(screen.getByRole('button', { name: 'Yes, let it read my CV' }));

    await waitFor(() => expect(prefs().aiConsent).toBe(true));
    expect(screen.queryByRole('heading', { name: 'May the AI read your CV?' })).not.toBeInTheDocument();
  });

  it('takes a no, does not ask again, and leaves the switch in Settings', async () => {
    const page = renderRoute('/matches');
    const user = userEvent.setup();
    await user.click(await screen.findByRole('button', { name: 'No, keep it off' }));
    expect(screen.queryByRole('heading', { name: 'May the AI read your CV?' })).not.toBeInTheDocument();
    expect(prefs().aiConsent).toBe(false);
    page.unmount();

    renderRoute('/settings?tab=privacy');
    const toggle = await screen.findByRole('switch', { name: 'Let the AI read my CV' });
    expect(toggle).toHaveAttribute('aria-checked', 'false');
    await user.click(toggle);
    await waitFor(() => expect(prefs().aiConsent).toBe(true));
    await user.click(await screen.findByRole('switch', { name: 'Let the AI read my CV', checked: true }));
    await waitFor(() => expect(prefs().aiConsent).toBe(false));
  });

  it('says in the Copilot that it cannot see the CV', async () => {
    renderRoute('/copilot');
    expect(await screen.findByText(/The Copilot can’t see your CV/)).toBeInTheDocument();
  });

  it('keeps the answer when search preferences are saved', async () => {
    prefs().aiConsent = true;
    renderRoute('/settings?tab=search');
    const user = userEvent.setup();
    const roles = await screen.findByLabelText(/Roles/);
    await user.type(roles, ', Tester');
    const [save] = screen.getAllByRole('button', { name: /^Save/ });
    if (save) await user.click(save);
    await waitFor(() => expect(prefs().roles).toContain('Tester'));
    expect(prefs().aiConsent).toBe(true);
  });
});
