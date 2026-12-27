import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { db } from '@/mocks/db';
import { renderRoute, signInDemo } from '@/test/render';

import { sampleResume } from './samples';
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

  it('keeps several CVs: adding one asks for its file, and switching back brings the first one', async () => {
    signInDemo();
    saveResume(sampleResume());
    const user = userEvent.setup();
    renderRoute('/cv');
    await user.click(await screen.findByRole('button', { name: 'Add a CV' }));
    await user.type(screen.getByLabelText('Name'), 'Backend');
    await user.click(screen.getByRole('radio', { name: 'One-page CV, sent to jobs' }));
    await user.click(screen.getByRole('button', { name: 'Add and upload' }));

    expect(await screen.findByRole('button', { name: 'Start from the template' })).toBeInTheDocument();
    const library = screen.getByRole('group', { name: 'Your CVs' });
    expect(within(library).getByRole('button', { name: /^Backend/ })).toHaveAttribute('aria-pressed', 'true');

    await user.click(within(library).getByRole('button', { name: /My CV/ }));
    expect(
      await screen.findByRole('button', { name: /^Edit Software Engineering Intern/ }),
    ).toBeInTheDocument();
    expect(stored()?.name).toBe(sampleResume().name);
  });

  it('opens an entry to edit its bullets, and removing it can be undone', async () => {
    signInDemo();
    saveResume(sampleResume());
    const user = userEvent.setup();
    renderRoute('/cv?tab=resume');
    await user.click(await screen.findByRole('button', { name: /^Edit Software Engineering Intern/ }));
    expect(screen.getByLabelText('Bullet 1')).toHaveValue(sampleResume().experience[0]!.bullets[0]);

    const row = screen.getByRole('button', { name: /^Edit Software Engineering Intern/ }).closest('li')!;
    await user.click(within(row).getByRole('button', { name: /^More for/ }));
    await user.click(within(row).getByRole('button', { name: 'Remove' }));
    expect(
      screen.queryByRole('button', { name: /^Edit Software Engineering Intern/ }),
    ).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Undo' }));
    expect(screen.getByRole('button', { name: /^Edit Software Engineering Intern/ })).toBeInTheDocument();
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

  it('shows an uploaded CV as the file, and only edits a copy when asked', async () => {
    signInDemo();
    saveResume({
      ...sampleResume(),
      origin: 'pdf',
      summary: 'Backend developer.',
      headings: { projects: 'AI & Machine Learning Projects' },
    });
    const user = userEvent.setup();
    renderRoute('/cv?tab=resume');
    expect(await screen.findByText(/This is your file, unchanged/)).toBeInTheDocument();
    // No form until the person chooses to edit.
    expect(screen.queryByLabelText('Full name')).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'What JobRadar read' }));
    const page = screen.getByRole('article', { name: 'CV preview' });
    expect(within(page).getByRole('heading', { name: 'AI & Machine Learning Projects' })).toBeInTheDocument();
    expect(within(page).getByText('Backend developer.')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Edit in the template' }));
    expect(screen.getByLabelText('Full name')).toHaveValue('Nour Hassan');
    expect((JSON.parse(localStorage.getItem(RESUME_KEY) ?? '{}') as { origin: string }).origin).toBe(
      'editor',
    );
  });

  it('asks for a CV before an ATS check', async () => {
    signInDemo();
    renderRoute('/cv?tab=ats');
    expect(await screen.findByText('No CV to check yet')).toBeInTheDocument();
  });
});

describe('CV studio: three steps', () => {
  it('shows three steps, and old links land on the step that now holds them', async () => {
    signInDemo();
    renderRoute('/cv?tab=suggestions');
    const tabs = await screen.findAllByRole('tab');
    expect(tabs.map((tab) => tab.textContent.replace(/\d+$/, '').trim())).toEqual([
      'My CV',
      'Fit to a job',
      'Bullets',
    ]);
    expect(screen.getByRole('tab', { name: /Bullets/ })).toHaveAttribute('aria-selected', 'true');
    expect(await screen.findByRole('heading', { name: 'Base CVs' })).toBeInTheDocument();
  });

  it('tailors on the server when there is no CV in this browser, and opens it when ready', async () => {
    signInDemo();
    const user = userEvent.setup();
    renderRoute('/cv?tab=versions');
    expect(await screen.findByRole('heading', { name: 'Tailor for a job' })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Tailored CVs' })).toBeInTheDocument();
    const tailor = await screen.findAllByRole('button', { name: /^(Tailor CV|Tailor again)$/ });
    await user.click(tailor[0]!);
    expect(
      await screen.findByRole('heading', { name: 'Tailored CV' }, { timeout: 5000 }),
    ).toBeInTheDocument();
    expect(await screen.findByRole('button', { name: 'Download PDF' })).toBeInTheDocument();
  });

  it('tailors the CV in this browser lightly, shows what changed and keeps the original one tap away', async () => {
    signInDemo();
    saveResume(sampleResume());
    const user = userEvent.setup();
    renderRoute('/cv?tab=versions');
    const tailor = await screen.findAllByRole('button', { name: 'Tailor CV' });
    await user.click(tailor[0]!);
    expect(await screen.findByRole('heading', { name: 'Tailored CV' })).toBeInTheDocument();
    expect(await screen.findByText(/of the job’s keywords/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Download tailored PDF' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Use original' })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Original' }));
    expect(screen.getByRole('button', { name: 'Original' })).toHaveAttribute('aria-pressed', 'true');
  });
  it('says why the last tailoring failed and offers to try again', async () => {
    signInDemo();
    // A newer FAILED version on top for every posting: each row's latest CV is the failed one.
    const failed = db.postings.map((p, i) => ({
      id: `cv-failed-${i}`,
      bulletIds: [],
      matchedKeywords: [],
      missingKeywords: [],
      postingId: p.id,
      status: 'FAILED' as const,
      error: 'Your bullets could not fill a page for this job.',
      pdfUrl: null,
      pageCount: null,
    }));
    db.cvVersions.unshift(...failed);
    renderRoute('/cv?tab=tailor');
    expect(await screen.findByRole('heading', { name: 'Tailor for a job' })).toBeInTheDocument();
    const reasons = await screen.findAllByText(
      'The last try did not work: Your bullets could not fill a page for this job.',
    );
    expect(reasons.length).toBeGreaterThan(0);
    expect(screen.getAllByRole('button', { name: 'Try again' })).toHaveLength(reasons.length);
  });
});
