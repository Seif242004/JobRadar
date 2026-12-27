import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { followUpMessage } from '@/features/applications/followUpMessage';
import { byDay } from '@/features/notifications/byDay';
import { daysUntil, formatDeadline } from '@/lib/time';
import { db } from '@/mocks/db';
import { server } from '@/mocks/server';
import type { Notification } from '@/api/notifications';
import { renderRoute, signInDemo } from './render';

const NOON = Date.parse('2026-12-27T10:00:00Z');

describe('dates in plain words', () => {
  it('counts days by the calendar, not by hours', () => {
    expect(formatDeadline('2026-12-27T21:00:00Z', NOON)).toBe('Closes today');
    // One in the morning in Cairo is already the next day.
    expect(formatDeadline('2026-12-27T23:00:00Z', NOON)).toBe('Closes tomorrow');
    expect(formatDeadline('2027-01-01T10:00:00Z', NOON)).toBe('Closes in 5 days');
    expect(formatDeadline('2027-02-01T10:00:00Z', NOON)).toBe('Closes 1 Feb');
    expect(formatDeadline('2026-12-20T10:00:00Z', NOON)).toBe('Deadline was 20 Dec');
    expect(daysUntil('2026-12-26T10:00:00Z', NOON)).toBe(-1);
  });

  it('splits notifications into today, yesterday, this week and older', () => {
    const at = (sentAt: string) => ({ id: sentAt, sentAt }) as unknown as Notification;
    const groups = byDay(
      ['2026-12-27T08:00:00Z', '2026-12-26T08:00:00Z', '2026-12-23T08:00:00Z', '2026-12-01T08:00:00Z'].map(
        at,
      ),
      NOON,
    );
    expect(groups.map((g) => g.day)).toEqual(['today', 'yesterday', 'week', 'older']);
  });
});

describe('Matches', () => {
  beforeEach(() => {
    signInDemo();
    db.feedback.clear();
  });

  it('shows each filter in use, and drops one without touching the rest', async () => {
    const user = userEvent.setup();
    const { router } = renderRoute('/matches?band=ALL&kind=INTERNSHIP,FULL_TIME&days=30');
    const chips = await screen.findByRole('group', { name: 'Filters in use' });
    await user.click(within(chips).getByRole('button', { name: 'Remove filter: Internship' }));
    await waitFor(() => {
      expect(router.state.location.search).toContain('kind=FULL_TIME');
    });
    expect(router.state.location.search).toContain('days=30');
    expect(within(chips).queryByRole('button', { name: /Internship/ })).toBeNull();
  });

  it('marks a skipped job under All and puts it back', async () => {
    const user = userEvent.setup();
    const id = db.postings.at(0)?.id ?? '';
    db.feedback.set(id, 'SKIPPED');
    renderRoute('/matches?band=ALL');
    const back = await screen.findByRole('button', { name: /^Put .* back in my matches$/ });
    expect(screen.getByText('Skipped')).toBeInTheDocument();
    await user.click(back);
    await waitFor(() => {
      expect(db.feedback.has(id)).toBe(false);
    });
    expect(screen.queryByText('Skipped')).toBeNull();
  });

  it('is read from the keyboard: j and k move, s saves, x hides and moves on, / searches', async () => {
    const user = userEvent.setup();
    renderRoute('/matches?band=ALL');
    const panel = await screen.findByRole('tabpanel');
    await waitFor(() => {
      expect(panel.querySelectorAll('[data-job]').length).toBeGreaterThan(3);
    });
    const ids = [...panel.querySelectorAll<HTMLElement>('[data-job]')].map((c) => c.dataset.job ?? '');
    const on = () => document.activeElement?.closest<HTMLElement>('[data-job]')?.dataset.job;
    await user.keyboard('jj');
    expect(on()).toBe(ids[1]);
    await user.keyboard('k');
    expect(on()).toBe(ids[0]);
    await user.keyboard('s');
    await waitFor(() => {
      expect(db.feedback.get(ids[0] ?? '')).toBe('SAVED');
    });
    await user.keyboard('x');
    await waitFor(() => {
      expect(db.feedback.get(ids[0] ?? '')).toBe('HIDDEN');
    });
    expect(on()).toBe(ids[1]);
    await user.keyboard('/');
    expect(document.activeElement).toHaveAttribute('type', 'search');
  });
});

describe('the job page', () => {
  beforeEach(() => {
    signInDemo();
  });

  it('says a closed job is closed and offers similar ones instead of Apply', async () => {
    const posting = db.postings.find((p) => !db.applications.some((a) => a.postingId === p.id));
    server.use(
      http.get('*/api/postings/:id', () =>
        HttpResponse.json({ ...posting, closedAt: new Date(Date.now() - 2 * 86_400_000).toISOString() }),
      ),
    );
    renderRoute(`/postings/${posting?.id ?? ''}`);
    expect(await screen.findByText(/^This job closed/)).toBeInTheDocument();
    expect(await screen.findByRole('link', { name: 'Find similar jobs' })).toHaveAttribute(
      'href',
      expect.stringContaining('/matches?band=ALL'),
    );
    expect(screen.queryByRole('link', { name: /^(Apply on .*|Open the application)$/ })).toBeNull();
  });

  it('tells the story of an application and moves it on', async () => {
    const user = userEvent.setup();
    const app = db.applications.find((a) => a.status === 'APPLIED_MANUALLY');
    renderRoute(`/postings/${app?.postingId ?? ''}`);
    const steps = await screen.findByRole('list', { name: 'What happened so far' });
    expect(within(steps).getByText('Applied myself')).toBeInTheDocument();
    await user.selectOptions(screen.getByLabelText('Heard back? Move it on'), 'INTERVIEW');
    await waitFor(() => {
      expect(app?.status).toBe('INTERVIEW');
    });
    expect(await within(steps).findByText('Interview')).toBeInTheDocument();
  });

  it('writes the follow-up for the person to send', () => {
    const { subject, body } = followUpMessage(
      { title: 'Backend Intern', company: 'Valeo', sentAt: '2026-12-10T10:00:00Z' },
      'Layla Mansour',
    );
    expect(subject).toBe('Following up on my Backend Intern application');
    expect(body).toMatch(/^Hi Valeo team,\n\nI applied for the Backend Intern position on 10 Dec/);
    expect(body).toMatch(/Best regards,\nLayla Mansour$/);
  });
});

describe('Applications', () => {
  beforeEach(() => {
    signInDemo();
  });

  it('opens on the tracker when nothing waits for review', async () => {
    db.applications = db.applications.filter((a) => a.status !== 'PROPOSED');
    renderRoute('/applications');
    expect(await screen.findByRole('tab', { name: 'Tracker', selected: true })).toBeInTheDocument();
  });

  it('folds finished stages away on a phone and searches all of them', async () => {
    const user = userEvent.setup();
    const [app] = db.applications.filter((a) => a.status === 'APPLIED_MANUALLY');
    if (app) Object.assign(app, { status: 'REJECTED', companyName: 'Zebra Works' });
    renderRoute('/applications?tab=tracker');
    const drawer = (await screen.findByText(/^Finished \(\d+\)$/)).closest('details');
    expect(drawer?.open).toBe(false);
    await user.type(screen.getByRole('searchbox', { name: 'Search your applications' }), 'zebra');
    await waitFor(() => {
      expect(screen.getByText('Finished (1)').closest('details')?.open).toBe(true);
    });
    await user.type(screen.getByRole('searchbox', { name: 'Search your applications' }), 'zzz');
    expect(await screen.findByText(/^No application matches/)).toBeInTheDocument();
  });

  it('shows no response rate before anything was sent', async () => {
    db.applications = [];
    renderRoute('/applications?tab=stats');
    expect(await screen.findByText('Not yet')).toBeInTheDocument();
    expect(screen.queryByText('0%')).toBeNull();
  });
});

describe('a new account', () => {
  it('is told its jobs are being scored, and the radar looks again by itself', async () => {
    signInDemo();
    const setUp = [...db.profiles.values()].map((p) => p.preferences);
    for (const p of setUp) p.onboardingCompletedAt = new Date().toISOString();
    let asked = 0;
    server.use(
      http.get('*/api/opening', () => new HttpResponse(null, { status: 404 })),
      http.get('*/api/matches', () => {
        asked++;
        return HttpResponse.json({ items: [], nextCursor: null });
      }),
    );
    vi.useFakeTimers({ shouldAdvanceTime: true });
    try {
      renderRoute('/');
      expect(await screen.findByText('Scoring jobs against your CV')).toBeInTheDocument();
      const before = asked;
      await vi.advanceTimersByTimeAsync(11_000);
      expect(asked).toBeGreaterThan(before);
    } finally {
      vi.useRealTimers();
    }
  });
});
