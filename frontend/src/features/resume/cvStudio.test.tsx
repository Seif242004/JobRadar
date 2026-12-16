import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { renderRoute, signInDemo } from '@/test/render';
import { sampleResume } from './model';
import { RESUME_KEY, saveResume } from './storage';

const stored = () => JSON.parse(localStorage.getItem(RESUME_KEY) ?? 'null') as { name: string } | null;

describe('CV studio: My CV', () => {
  it('starts from the template, then edits update the page and are saved in the browser', async () => {
    signInDemo();
    const user = userEvent.setup();
    renderRoute('/cv');
    await user.click(await screen.findByRole('button', { name: 'Start from the template' }));

    expect(stored()?.name).toBe('Nour Hassan');

    // A phone-sized screen shows the form and the page one at a time.
    const name = screen.getByLabelText('Full name');
    await user.clear(name);
    await user.type(name, 'Seif Tamer');
    expect(stored()?.name).toBe('Seif Tamer');

    await user.click(screen.getByRole('button', { name: 'Preview' }));
    const page = screen.getByRole('article', { name: 'CV preview' });
    expect(within(page).getByText('Seif Tamer')).toBeInTheDocument();
    expect(within(page).getByRole('heading', { name: 'Experience' })).toBeInTheDocument();
    expect(screen.queryByLabelText('Full name')).not.toBeInTheDocument();
  });

  it('opens an entry to edit its bullets, and removing it can be undone', async () => {
    signInDemo();
    saveResume(sampleResume());
    const user = userEvent.setup();
    renderRoute('/cv?tab=resume');
    await user.click(await screen.findByRole('button', { name: 'Edit Software Engineering Intern' }));
    expect(screen.getByLabelText('Bullet 1')).toHaveValue(sampleResume().experience[0]!.bullets[0]);

    const row = screen.getByRole('button', { name: 'Edit Software Engineering Intern' }).closest('li')!;
    await user.click(within(row).getByRole('button', { name: 'Remove' }));
    expect(
      screen.queryByRole('button', { name: 'Edit Software Engineering Intern' }),
    ).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Undo' }));
    expect(screen.getByRole('button', { name: 'Edit Software Engineering Intern' })).toBeInTheDocument();
  });

  it('checks the CV against a pasted job and lists missing keywords', async () => {
    signInDemo();
    saveResume(sampleResume());
    const user = userEvent.setup();
    renderRoute('/cv?tab=ats');
    const job = await screen.findByLabelText('Job description');
    await user.click(job);
    await user.paste('Backend intern. Java, Spring Boot, Kafka and Kubernetes on AWS.');
    expect(await screen.findByText('kafka')).toBeInTheDocument();
    expect(screen.getByText('ATS score')).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'What to fix' })).toBeInTheDocument();
  });

  it('asks for a CV before an ATS check', async () => {
    signInDemo();
    renderRoute('/cv?tab=ats');
    expect(await screen.findByText('No CV to check yet')).toBeInTheDocument();
  });
});
