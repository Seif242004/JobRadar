import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';
import { nextInterview } from '@/features/applications/interviews';
import { interviewEvent } from '@/features/posting/calendar';
import type { Application } from '@/api/applications';
import { formatWhen } from '@/lib/time';
import { db } from '@/mocks/db';
import { server } from '@/mocks/server';
import { renderRoute, signInDemo } from './render';

const HOUR = 3_600_000;

describe('Matches: order, saved count and hidden jobs', () => {
  beforeEach(() => {
    signInDemo();
    db.feedback.clear();
  });

  it('sorts by newest, and by the nearest closing date under Closing soon', async () => {
    const user = userEvent.setup();
    const asked: string[] = [];
    server.events.on('request:start', ({ request }) => {
      const url = new URL(request.url);
      if (url.pathname.endsWith('/api/matches')) asked.push(url.searchParams.get('sort') ?? 'none');
    });
    const { router } = renderRoute('/matches?band=ALL');
    const order = await screen.findByRole('combobox', { name: 'Sort by' });
    expect(order).toHaveValue('BEST');
    await user.selectOptions(order, 'Newest');
    await waitFor(() => {
      expect(asked.at(-1)).toBe('NEWEST');
    });
    expect(router.state.location.search).toContain('sort=NEWEST');
    await router.navigate('/matches?band=DEADLINE');
    await waitFor(() => {
      expect(asked.at(-1)).toBe('CLOSING');
    });
    server.events.removeAllListeners();
  });

  it('keeps hidden jobs in reach and puts one back', async () => {
    const user = userEvent.setup();
    const id = db.postings.at(0)?.id ?? '';
    db.feedback.set(id, 'HIDDEN');
    renderRoute('/matches?band=ALL');
    await user.click(await screen.findByRole('button', { name: 'Jobs you hid (1)' }));
    await user.click(await screen.findByRole('button', { name: /^Put .* back in my matches$/ }));
    await waitFor(() => {
      expect(db.feedback.has(id)).toBe(false);
    });
    expect(await screen.findByText(/^Nothing hidden/)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Back to all matches' }));
    await waitFor(() => {
      expect(document.querySelector(`[data-job="${id}"]`)).not.toBeNull();
    });
    expect(screen.queryByRole('button', { name: /^Jobs you hid/ })).toBeNull();
  });

  it('counts the saved jobs on their tab, as they are saved', async () => {
    const user = userEvent.setup();
    db.feedback.set(db.postings.at(1)?.id ?? '', 'SAVED');
    renderRoute('/matches?band=ALL');
    const tab = await screen.findByRole('tab', { name: /^Saved/ });
    await waitFor(() => {
      expect(tab).toHaveTextContent('1');
    });
    await user.click((await screen.findAllByRole('button', { name: /^Save /, pressed: false }))[0]!);
    await waitFor(() => {
      expect(tab).toHaveTextContent('2');
    });
  });

  it('offers none of it on a server that cannot do it', async () => {
    server.use(
      http.get('*/api/matches/stats', () =>
        HttpResponse.json({ perBand: {}, perFit: { TOP: 3 }, newHotToday: 0, total: 3 }),
      ),
    );
    renderRoute('/matches?band=ALL');
    expect((await screen.findAllByRole('button', { name: /^Save / })).length).toBeGreaterThan(0);
    expect(screen.queryByRole('combobox', { name: 'Sort by' })).toBeNull();
  });
});

describe('an application', () => {
  const inStage = (status: Application['status']) => {
    const app = db.applications.find((a) => a.status === status);
    if (!app) throw new Error(`the demo has no ${status} application`);
    return app;
  };
  beforeEach(() => {
    signInDemo();
  });

  it('goes back to where it was after a wrong stage', async () => {
    const user = userEvent.setup();
    const app = inStage('APPLIED_MANUALLY');
    renderRoute(`/postings/${app.postingId}`);
    await user.selectOptions(await screen.findByLabelText('Heard back? Move it on'), 'Rejected');
    await user.click(await screen.findByRole('button', { name: 'Undo' }));
    expect(await screen.findByText('Back to Applied myself.')).toBeInTheDocument();
    expect(app.status).toBe('APPLIED_MANUALLY');
  });

  it('keeps notes, and an interview time that shows above the tracker', async () => {
    const user = userEvent.setup();
    const app = inStage('INTERVIEW');
    app.notes = null;
    app.interviewAt = null;
    const { router } = renderRoute(`/postings/${app.postingId}`);
    await user.type(await screen.findByRole('textbox', { name: /^Your notes/ }), 'Ask about the team');
    await user.click(screen.getByRole('button', { name: 'Save notes' }));
    await waitFor(() => {
      expect(app.notes).toBe('Ask about the team');
    });
    const at = new Date(Date.now() + 26 * HOUR);
    const local = new Date(at.getTime() - at.getTimezoneOffset() * 60_000).toISOString().slice(0, 16);
    const when = screen.getByLabelText('When is the interview?');
    await user.clear(when);
    await user.type(when, local);
    await user.click(await screen.findByRole('button', { name: 'Save time' }));
    await waitFor(() => {
      expect(app.interviewAt?.slice(0, 16)).toBe(at.toISOString().slice(0, 16));
    });
    expect(await screen.findByRole('button', { name: 'Add to my calendar' })).toBeInTheDocument();
    await router.navigate('/applications?tab=tracker');
    expect(await screen.findByRole('link', { name: /^Next interview/ })).toHaveAttribute(
      'href',
      expect.stringContaining(app.postingId),
    );
    expect(screen.getByText('Ask about the team')).toBeInTheDocument();
  });

  it('is asked about again later when a follow-up is put off', async () => {
    const user = userEvent.setup();
    renderRoute('/applications?tab=followUps');
    const rows = await screen.findAllByRole('button', { name: 'Remind me in 3 days' });
    await user.click(rows[0]!);
    expect(await screen.findByText('We will remind you again in 3 days.')).toBeInTheDocument();
    expect(screen.queryAllByRole('button', { name: 'Remind me in 3 days' })).toHaveLength(rows.length - 1);
  });
});

describe('the interview in words and in the calendar', () => {
  it('says today, tomorrow, then the day', () => {
    const now = new Date(2026, 11, 27, 10).getTime();
    expect(formatWhen(new Date(2026, 11, 27, 15).toISOString(), now)).toBe('today at 15:00');
    expect(formatWhen(new Date(2026, 11, 28, 9, 30).toISOString(), now)).toBe('tomorrow at 09:30');
    expect(formatWhen(new Date(2027, 0, 5, 15).toISOString(), now)).toBe('Tue 5 Jan at 15:00');
  });

  it('takes the nearest one ahead and leaves out what is over', () => {
    const now = Date.now();
    const app = (id: string, status: string, hours: number) =>
      ({ id, status, interviewAt: new Date(now + hours * HOUR).toISOString() }) as Application;
    expect(
      nextInterview(
        [
          app('late', 'INTERVIEW', 50),
          app('no', 'REJECTED', 2),
          app('past', 'INTERVIEW', -5),
          app('next', 'INTERVIEW', 20),
        ],
        now,
      )?.id,
    ).toBe('next');
  });

  it('moves the same calendar event when the time changes', () => {
    const event = interviewEvent(
      {
        id: 'a1',
        title: 'Backend, Java',
        company: 'Acme',
        at: '2027-01-05T13:00:00Z',
        notes: 'Line one\nLine two',
      },
      'https://example.com/postings/1',
      new Date('2026-12-27T10:00:00Z'),
    );
    expect(event).toContain('UID:interview-a1@jobradar');
    expect(event).toContain('DTSTART:20270105T130000Z');
    expect(event).toContain('DTEND:20270105T140000Z');
    expect(event).toContain('SUMMARY:Interview: Backend\\, Java\\, Acme');
    expect(event).toContain('DESCRIPTION:Line one\\nLine two');
    expect(event.match(/BEGIN:VALARM/g)).toHaveLength(2);
  });
});

describe('Settings', () => {
  it('signs the other devices out and says so', async () => {
    const user = userEvent.setup();
    signInDemo();
    renderRoute('/settings');
    await user.click(await screen.findByRole('button', { name: 'Sign out other devices' }));
    expect(await screen.findByText('Other devices are signed out within a few minutes.')).toBeInTheDocument();
  });

  it('says so when the server is still the old one', async () => {
    const user = userEvent.setup();
    signInDemo();
    server.use(http.post('*/api/users/me/sign-out-others', () => new HttpResponse(null, { status: 404 })));
    renderRoute('/settings');
    const section = (await screen.findByRole('button', { name: 'Sign out other devices' })).closest(
      'section',
    );
    await user.click(within(section!).getByRole('button', { name: 'Sign out other devices' }));
    expect(await screen.findByText(/^The server does not have this yet/)).toBeInTheDocument();
  });
});
