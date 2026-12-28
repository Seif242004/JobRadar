import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { http, HttpResponse } from 'msw';
import { db } from '@/mocks/db';
import { server } from '@/mocks/server';
import { renderRoute, signInDemo } from '@/test/render';

import { sampleResume } from './samples';
import { loadResume, RESUME_KEY, saveResume } from './storage';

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

    await user.click(screen.getByRole('button', { name: 'Page' }));
    expect(screen.getByRole('region', { name: 'Your CV' })).toBeInTheDocument();
    expect(screen.queryByLabelText('Full name')).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Fixes' }));
    expect(screen.getByRole('heading', { name: 'Your CV score' })).toBeInTheDocument();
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
    expect(await screen.findByRole('heading', { name: 'Your CV score' })).toBeInTheDocument();
    expect(stored()?.name).toBe(sampleResume().name);
  });

  it('opens an entry to edit its bullets, and removing it can be undone', async () => {
    signInDemo();
    saveResume(sampleResume());
    const user = userEvent.setup();
    renderRoute('/cv?tab=resume');
    await user.click(await screen.findByRole('button', { name: 'Edit text' }));
    await user.click(await screen.findByRole('button', { name: /^Edit Software Engineering Intern/ }));
    expect(screen.getByLabelText('Bullet 1')).toHaveValue(sampleResume().experience[1]!.bullets[0]);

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
    expect(await screen.findByText('Kafka')).toBeInTheDocument();
    expect(screen.getByText('ATS score')).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'What to fix' })).toBeInTheDocument();

    // Having it is one press, and the skill is then in the CV.
    await user.click(screen.getByRole('button', { name: 'I have this: add Kafka to my CV' }));
    expect(screen.queryByRole('button', { name: /add Kafka to/ })).not.toBeInTheDocument();
    expect(loadResume()?.skills.some((s) => s.items.endsWith(', Kafka'))).toBe(true);
  });

  it('says what an uploaded CV loses points for, and fixes it', async () => {
    signInDemo();
    const cv = sampleResume();
    const [job] = cv.experience;
    if (job) {
      job.role = 'Sofware Engineering Intern';
      job.bullets = [
        'I was making REST services with nodejs and mysql for the orders team',
        'Assisted in preparing the weekly report for the managers',
        'Reviewed the pull requests of two colleagues before every release',
      ];
    }
    saveResume({ ...cv, origin: 'pdf' });
    const user = userEvent.setup();
    renderRoute('/cv');
    const box = (await screen.findByRole('heading', { name: 'Your CV score' })).closest('section')!;
    const score = () => Number(/\d+/.exec(within(box).getByRole('status').textContent)?.[0]);
    const before = score();
    expect(before).toBeLessThan(97);

    // The simple things go in one press, and one press takes them back.
    await user.click(screen.getByRole('button', { name: /^Fix \d+ simple things$/ }));
    await waitFor(() => expect(score()).toBeGreaterThan(before));
    const edited = () => loadResume()?.experience.find((e) => e.id === job?.id);
    const bullets = () => edited()?.bullets ?? [];
    expect(bullets()[0]).toBe('Made REST services with Node.js and MySQL for the orders team');
    expect(edited()?.role).toBe('Software Engineering Intern');
    // What the file said is kept, so the page can follow the changes.
    expect(loadResume()?.read?.experience[0]?.bullets[0]).toMatch(/^I was making/);

    // A new wording waits for the person.
    const between = score();
    const row = screen.getByRole('button', { name: /Start with what you did/ });
    if (row.getAttribute('aria-expanded') !== 'true') await user.click(row);
    expect(
      screen.getByText('Contributed to preparing the weekly report for the managers'),
    ).toBeInTheDocument();
    expect(bullets()[1]).toMatch(/^Assisted/);
    await user.click(within(row.closest('li')!).getByRole('button', { name: 'Use this' }));
    await waitFor(() => expect(score()).toBeGreaterThan(between));
    expect(bullets()[1]).toBe('Contributed to preparing the weekly report for the managers');
  });

  it('keeps what was skipped in the list, still counted, until it is brought back', async () => {
    signInDemo();
    saveResume({ ...sampleResume(), phone: '' });
    const user = userEvent.setup();
    renderRoute('/cv');
    const row = await screen.findByRole('button', { name: /No phone number/ });
    if (row.getAttribute('aria-expanded') !== 'true') await user.click(row);
    await user.click(within(row.closest('li')!).getByRole('button', { name: 'Skip' }));
    expect(screen.queryByRole('button', { name: /No phone number/ })).not.toBeInTheDocument();
    await user.click(screen.getByText('Skipped (1)'));
    await user.click(screen.getByRole('button', { name: 'Bring back' }));
    expect(screen.getByRole('button', { name: /No phone number/ })).toBeInTheDocument();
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
    expect(screen.getByRole('button', { name: 'Download PDF' })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Original' }));
    expect(screen.getByRole('button', { name: 'Download original' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Original' })).toHaveAttribute('aria-pressed', 'true');
  });

  it('says why the AI gave nothing, and asks again when that can help', async () => {
    signInDemo();
    saveResume(sampleResume());
    let asked = 0;
    server.use(
      http.post('*/cv-plan', () => {
        asked += 1;
        return HttpResponse.json(
          { type: `https://jobradar.dev/problems/${asked === 1 ? 'ai-busy' : 'ai-limit'}`, title: 'x' },
          { status: 503 },
        );
      }),
    );
    const user = userEvent.setup();
    renderRoute('/cv?tab=versions');
    await user.click((await screen.findAllByRole('button', { name: 'Tailor CV' }))[0]!);
    await user.click(await screen.findByRole('button', { name: 'Fit with AI' }));
    expect(
      await screen.findByText(/too busy or slow right now\. The built-in rules fitted this CV/),
    ).toBeInTheDocument();
    expect(screen.queryByText(/key for an AI model/)).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Try again' }));
    expect(await screen.findByText(/Today’s AI answers are used up/)).toBeInTheDocument();
    // Asking again today would not help, so only the rules are offered.
    expect(screen.queryByRole('button', { name: 'Try again' })).not.toBeInTheDocument();
  });

  it('warns about a weak CV before it is sent, and takes a skill the person has into it', async () => {
    signInDemo();
    const cv = { ...sampleResume(), email: '', phone: '', summary: '', links: [] };
    cv.experience.forEach((e) => (e.bullets = ['I was responsible for many tasks']));
    cv.skills = cv.skills.map((s) => ({ ...s, items: 'Teamwork' }));
    saveResume(cv);
    const user = userEvent.setup();
    renderRoute('/cv?tab=versions');
    const tailor = await screen.findAllByRole('button', { name: 'Tailor CV' });
    await user.click(tailor[0]!);
    expect(await screen.findByText(/This CV scores \d+ out of 100, so fix it/)).toBeInTheDocument();
    const missing = (await screen.findByRole('heading', { name: 'The job also asks for' })).closest(
      'section',
    )!;
    const [first] = within(missing).getAllByRole('button');
    const skill = first!.textContent;
    await user.click(first!);
    expect(loadResume()?.skills.some((s) => s.items.endsWith(skill))).toBe(true);
    expect(within(missing).queryByRole('button', { name: skill })).not.toBeInTheDocument();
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
