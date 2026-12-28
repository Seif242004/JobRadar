import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { saveResume } from '@/features/resume/storage';
import { sampleResume } from '@/features/resume/samples';
import { db, profileFor, resetDb } from '@/mocks/db';
import { mockId } from '@/mocks/random';
import { seedProfile } from '@/mocks/seed';
import { renderRoute, signInDemo } from './render';

const NEW_USER = mockId('usr', 77);

/** Mona has just signed up and has nothing but a name and an e-mail. */
function signUp() {
  const user = { id: NEW_USER, email: 'mona@example.com', displayName: 'Mona Ali', roles: ['USER'] };
  db.users.set(user.email, { ...user, createdAt: null, lastLoginAt: null });
  db.profiles.set(NEW_USER, seedProfile(NEW_USER, false));
  signInDemo(NEW_USER);
}

describe('signing up', () => {
  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    signUp();
  });
  afterEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    resetDb();
  });

  it('asks the field first and carries it, the name and the CV through every step', async () => {
    const mine = sampleResume('FINANCE');
    saveResume({
      ...mine,
      name: 'Mona Ali',
      experience: mine.experience.map((e) => ({ ...e, bullets: e.bullets.map((b) => `${b} in 2026`) })),
      projects: [],
      skills: [],
    });
    const user = userEvent.setup();
    renderRoute('/welcome');

    await user.click(await screen.findByRole('button', { name: 'Finance' }));
    await waitFor(() => {
      expect(profileFor(NEW_USER).preferences.fields).toEqual(['FINANCE']);
    });
    await user.click(screen.getByRole('button', { name: 'Use these 6 lines and go on' }));

    expect(await screen.findByLabelText('Full name')).toHaveValue('Mona Ali');
    expect(screen.getByLabelText('Email')).toHaveValue('mona@example.com');
    expect(screen.getByText(/Finance graduate, accounting/)).toBeInTheDocument();
    expect(profileFor(NEW_USER).bullets).toHaveLength(6);
    await user.click(screen.getByRole('button', { name: 'Next' }));

    expect(await screen.findByLabelText('Roles')).toHaveValue('Accountant, Financial Analyst');
    await user.click(screen.getByRole('button', { name: 'Next' }));

    // One track for each of the first two roles.
    expect(await screen.findAllByLabelText('Track name')).toHaveLength(2);
    expect(screen.getAllByText(/IFRS, Bank Reconciliation/)).toHaveLength(2);
  });

  it('says what is missing at the end and leads back to it', async () => {
    const user = userEvent.setup();
    renderRoute('/welcome?step=tracks');
    await user.click(await screen.findByRole('button', { name: 'Finish setup' }));
    const alert = await screen.findByRole('alert');
    expect(alert).toHaveTextContent('Matching needs at least 5 lines from your CV, and you have 0.');
    await user.click(within(alert).getByRole('button', { name: 'Go to Your CV' }));
    expect(await screen.findByRole('heading', { name: 'Add your CV' })).toBeInTheDocument();
  });
});
