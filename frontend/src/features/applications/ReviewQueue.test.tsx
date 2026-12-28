import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { sampleResume } from '@/features/resume/samples';
import { saveResume } from '@/features/resume/storage';
import { db, DEMO_USER_ID, profileFor } from '@/mocks/db';
import { server } from '@/mocks/server';
import { renderWithProviders, signInDemo } from '@/test/render';
import { ReviewQueue } from './ReviewQueue';

const proposed = () => db.applications.filter((a) => a.status === 'PROPOSED');

/** Records every approve call the queue makes. */
function recordApprovals() {
  const calls: { path: string; ids: unknown; key: string | null }[] = [];
  server.events.on('request:start', ({ request }) => {
    const path = new URL(request.url).pathname;
    if (!path.endsWith('/approve')) return;
    void request
      .clone()
      .json()
      .catch(() => null)
      .then((body: { ids?: unknown } | null) => {
        calls.push({ path, ids: body?.ids, key: request.headers.get('Idempotency-Key') });
      });
  });
  return calls;
}

describe('ReviewQueue', () => {
  it('approves the whole selection in one request after confirming the emails', async () => {
    signInDemo();
    const user = userEvent.setup();
    const calls = recordApprovals();
    const queue = proposed();
    const emails = queue.filter((a) => a.channel === 'EMAIL');
    renderWithProviders(<ReviewQueue />);

    expect(await screen.findByText('2 of 10 application emails sent today')).toBeInTheDocument();
    expect(within(screen.getByRole('list')).getAllByRole('checkbox')).toHaveLength(queue.length);
    await user.click(screen.getByRole('checkbox', { name: 'Select all' }));
    await user.click(screen.getByRole('button', { name: `Approve ${String(queue.length)}` }));

    // Nothing goes out until the user confirms the exact list of emails.
    const dialog = await screen.findByRole('dialog', {
      name: `Send ${String(emails.length)} application emails now?`,
    });
    for (const a of emails)
      expect(within(dialog).getByText(`→ ${a.target ?? ''}`, { exact: false })).toBeInTheDocument();
    expect(calls).toHaveLength(0);
    // Sending is hold-to-confirm: press, keep holding until it fires, then let go.
    await holdToSend(
      user,
      within(dialog).getByRole('button', { name: `Hold to send ${String(emails.length)} emails` }),
    );

    expect(await screen.findByText(`Approved ${String(queue.length)}.`)).toBeInTheDocument();
    await waitFor(() => {
      expect(calls).toHaveLength(1);
    });
    expect(calls[0]?.path).toBe('/api/applications/approve');
    expect(calls[0]?.ids).toEqual(queue.map((a) => a.id));
    expect(calls[0]?.key).toBeTruthy();
    expect(proposed()).toEqual([]);
    for (const a of emails) expect(db.applications.find((x) => x.id === a.id)?.status).toBe('SENT');
    const results = screen.getByRole('region', { name: 'Last approval' });
    expect(within(results).getAllByRole('link', { name: /Apply on the site/ })).not.toHaveLength(0);
    server.events.removeAllListeners();
  });

  it('approves site applications without the email confirmation', async () => {
    signInDemo();
    const user = userEvent.setup();
    const site = proposed().find((a) => a.channel !== 'EMAIL')!;
    renderWithProviders(<ReviewQueue />);
    await user.click(
      await screen.findByRole('checkbox', { name: `${site.postingTitle ?? ''}, ${site.companyName ?? ''}` }),
    );
    await user.click(screen.getByRole('button', { name: 'Approve selected' }));
    expect(await screen.findByText(/^Approved: /)).toBeInTheDocument();
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(db.applications.find((a) => a.id === site.id)?.status).toBe('APPROVED');
  });

  it('approves one job from its own row', async () => {
    signInDemo();
    const user = userEvent.setup();
    const site = proposed().find((a) => a.channel !== 'EMAIL')!;
    renderWithProviders(<ReviewQueue />);
    await user.click(
      await screen.findByRole('button', {
        name: `Approve ${site.postingTitle ?? ''}, ${site.companyName ?? ''}`,
      }),
    );
    expect(await screen.findByText(/^Approved: /)).toBeInTheDocument();
    expect(db.applications.find((a) => a.id === site.id)?.status).toBe('APPROVED');
  });

  it('reads the real server’s answer: a number per item, the stage inside the application', async () => {
    signInDemo();
    const user = userEvent.setup();
    const site = proposed().find((a) => a.channel !== 'EMAIL')!;
    // As application-service sends it (BulkApprovalResponse). `status` was read as the stage, so every
    // approval ended in an error message although it had worked.
    server.use(
      http.post('/api/applications/approve', () => {
        site.status = 'APPROVED';
        return HttpResponse.json({
          results: [
            { id: site.id, outcome: 'APPROVED', status: 200, type: null, detail: null, application: site },
          ],
          approved: [site.id],
          capReached: false,
          dailyCap: 10,
          approvedToday: 0,
          capResetsAt: '2026-12-29T00:00:00Z',
        });
      }),
    );
    renderWithProviders(<ReviewQueue />);
    const name = `Approve ${site.postingTitle ?? ''}, ${site.companyName ?? ''}`;
    await user.click(await screen.findByRole('button', { name }));
    expect(await screen.findByText(/^Approved: /)).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByRole('button', { name })).toBeNull());
  });

  it('asks before one email goes out from its row', async () => {
    signInDemo();
    const user = userEvent.setup();
    const email = proposed().find((a) => a.channel === 'EMAIL')!;
    renderWithProviders(<ReviewQueue />);
    await user.click(
      await screen.findByRole('button', {
        name: `Approve ${email.postingTitle ?? ''}, ${email.companyName ?? ''}`,
      }),
    );
    const dialog = await screen.findByRole('dialog');
    expect(within(dialog).getAllByRole('listitem')).toHaveLength(1);
    expect(db.applications.find((a) => a.id === email.id)?.status).toBe('PROPOSED');
  });

  it('marks select-all as indeterminate for a partial selection', async () => {
    signInDemo();
    const user = userEvent.setup();
    renderWithProviders(<ReviewQueue />);
    const boxes = within(await screen.findByRole('list')).getAllByRole('checkbox');
    await user.click(boxes[0]!);
    const all = screen.getByRole<HTMLInputElement>('checkbox', { name: 'Select all' });
    expect(all.indeterminate).toBe(true);
    expect(all.checked).toBe(false);
  });

  it('blocks more emails than the daily cap has left', async () => {
    db.approvedToday = 9; // cap 10: one email left, two email applications proposed
    signInDemo();
    const user = userEvent.setup();
    renderWithProviders(<ReviewQueue />);
    await screen.findByText('9 of 10 application emails sent today');
    await user.click(screen.getByRole('checkbox', { name: 'Select all' }));
    expect(screen.getByRole('alert')).toHaveTextContent('Only 1 more email can go out today');
    expect(screen.getByRole('button', { name: /^Approve \d+$/ })).toBeDisabled();
  });

  it('keeps email applications in the queue when Gmail is not connected', async () => {
    db.gmailLinked = false;
    signInDemo();
    const user = userEvent.setup();
    const email = proposed().find((a) => a.channel === 'EMAIL')!;
    renderWithProviders(<ReviewQueue />);
    await user.click(
      await screen.findByRole('checkbox', {
        name: `${email.postingTitle ?? ''}, ${email.companyName ?? ''}`,
      }),
    );
    expect(await screen.findByRole('alert')).toHaveTextContent('Gmail is not connected');
    await user.click(screen.getByRole('button', { name: 'Approve 1' }));
    await holdToSend(user, await screen.findByRole('button', { name: 'Hold to send 1 email' }));

    expect(await screen.findByText('0 went through, 1 need a look.')).toBeInTheDocument();
    const results = screen.getByRole('region', { name: 'Last approval' });
    expect(within(results).getByText(/was not sent/)).toBeInTheDocument();
    expect(within(results).getByRole('link', { name: 'Connect Gmail' })).toHaveAttribute(
      'href',
      '/settings#gmail',
    );
    expect(db.applications.find((a) => a.id === email.id)?.status).toBe('PROPOSED');
  });

  it('attaches a CV from the row of an email that has none, and then lets it be approved', async () => {
    signInDemo();
    const user = userEvent.setup();
    const email = proposed().find((a) => a.channel === 'EMAIL')!;
    email.cvVersionId = null;
    // An account from before sign-up kept the education: only the CV in this browser has it.
    const profile = profileFor(DEMO_USER_ID);
    profile.header.education = [];
    const cv = { ...sampleResume(), name: 'Farida Zein', projects: [] };
    cv.experience = cv.experience.map((e) => ({ ...e, bullets: ['Answered 40 customers a day by phone.'] }));
    saveResume(cv);
    renderWithProviders(<ReviewQueue />);
    const row = (await screen.findByRole('link', { name: email.postingTitle! })).closest('li')!;
    expect(within(row).queryByRole('button', { name: /^Approve/ })).not.toBeInTheDocument();
    await user.click(within(row).getByRole('button', { name: 'Attach a CV' }));

    // The CV opens, so nobody sends one they have not seen.
    expect(await screen.findByRole('dialog', {}, { timeout: 10_000 })).toBeInTheDocument();
    await waitFor(() =>
      expect(within(row).getByRole('button', { name: /^Approve/, hidden: true })).toBeEnabled(),
    );
    expect(profileFor(DEMO_USER_ID).header.education[0]?.school).toBe(cv.education[0]?.school);
  });
});

/** Presses and holds a hold-to-confirm button past its 0.9 s hold, then releases it. */
async function holdToSend(user: ReturnType<typeof userEvent.setup>, button: HTMLElement) {
  await user.pointer({ keys: '[MouseLeft>]', target: button });
  await new Promise((resolve) => setTimeout(resolve, 1100));
  await user.pointer({ keys: '[/MouseLeft]', target: button });
}
