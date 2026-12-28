import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';
import type { Posting } from '@/api/ingestion';
import { LIBRARY_KEY } from '@/features/resume/library';
import { emptyResume, type Resume } from '@/features/resume/model';
import { RESUME_KEY } from '@/features/resume/storage';
import { server } from '@/mocks/server';
import { renderWithProviders, signInDemo } from '@/test/render';
import { ColdEmailDialog } from './ColdEmailDialog';

// Invented CVs: a one-page CV and a Main CV whose lines must never reach the email.
const page: Resume = {
  ...emptyResume(),
  name: 'Omar Fathy',
  experience: [
    {
      id: 'e1',
      role: 'Backend Intern',
      company: 'Delta Pay',
      team: '',
      location: '',
      start: '',
      end: '',
      bullets: ['Built REST endpoints in Java'],
    },
  ],
};
const main: Resume = {
  ...emptyResume(),
  name: 'Omar Fathy',
  experience: [
    {
      id: 'm1',
      role: 'Lead',
      company: 'Secret Co',
      team: '',
      location: '',
      start: '',
      end: '',
      bullets: ['Led Java work at Secret Co'],
    },
  ],
};

const posting = {
  id: 'p1',
  title: 'Backend Engineer',
  companyName: 'Acme',
  description: 'Java services.',
  applyUrl: 'https://acme.com/careers/1',
  contactEmails: ['jobs@acme.com'],
} as unknown as Posting;

describe('ColdEmailDialog', () => {
  beforeEach(() => {
    localStorage.clear();
    localStorage.setItem(RESUME_KEY, JSON.stringify(page));
    localStorage.setItem(
      LIBRARY_KEY,
      JSON.stringify({
        version: 1,
        activeId: 'cv-first',
        items: [
          { id: 'cv-first', name: 'Backend', kind: 'page' },
          { id: 'cv-main', name: 'Main', kind: 'main', resume: main },
        ],
      }),
    );
    signInDemo();
  });

  it('drafts from the one-page CV, never the Main CV, and never sends', async () => {
    renderWithProviders(<ColdEmailDialog posting={posting} open onClose={() => undefined} />);

    const body = await screen.findByLabelText<HTMLTextAreaElement>('Email');
    expect(body.value).toContain('considered for the Backend Engineer position');
    expect(body.value).not.toContain('Secret Co');
    expect(screen.getByLabelText('To')).toHaveValue('jobs@acme.com');
    expect(screen.getByLabelText('Company website')).toHaveValue('https://acme.com');
    expect(screen.getByText(/Attach “Backend” before/)).toBeInTheDocument();
    const open = screen.getByRole('link', { name: 'Open in mail app' });
    expect(open.getAttribute('href')).toMatch(
      /^mailto:jobs@acme\.com\?subject=Backend%20Engineer%20role%20at%20Acme/,
    );
  });

  it('checks the company site and offers the addresses it lists', async () => {
    const user = userEvent.setup();
    renderWithProviders(<ColdEmailDialog posting={posting} open onClose={() => undefined} />);

    await user.click(await screen.findByRole('button', { name: 'Check site' }));

    expect(
      await screen.findByText('Acme builds software for businesses across Egypt and the Gulf.'),
    ).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Send to careers@acme.com' }));
    expect(screen.getByLabelText('To')).toHaveValue('careers@acme.com');
  });

  it('uses the AI draft when the person turns it on, and the template when there is no AI', async () => {
    const user = userEvent.setup();
    renderWithProviders(<ColdEmailDialog posting={posting} open onClose={() => undefined} />);

    await user.click(await screen.findByRole('button', { name: 'Write with AI' }));
    expect(
      await screen.findByText(/has no key for an AI model.*This is the built-in draft/),
    ).toBeInTheDocument();
    expect(screen.getByLabelText<HTMLTextAreaElement>('Email').value).toContain('Hi Acme team,');

    server.use(
      http.post('*/api/cold-email', () =>
        HttpResponse.json({
          subject: 'Backend Engineer role at Acme',
          body: 'Hi Acme team,\n\nAI draft.',
          model: 'nemotron',
        }),
      ),
    );
    await user.click(screen.getByRole('button', { name: 'Use the template' }));
    await user.click(screen.getByRole('button', { name: 'Write with AI' }));
    await waitFor(() => expect(screen.getByLabelText('Email')).toHaveValue('Hi Acme team,\n\nAI draft.'));
  });
});
