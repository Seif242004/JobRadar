import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { beforeAll, expect, it, vi } from 'vitest';
import { reloadOnNewRelease } from '@/app/newRelease';
import { applicationsCsv } from '@/features/settings/exportData';
import { listVersions, removeVersion } from '@/features/resume/library';

import { sampleResume } from '@/features/resume/samples';
import { saveResume } from '@/features/resume/storage';
import { withScheme } from '@/features/share/sharedLink';
import { clearDrafts } from '@/lib/useDraft';
import { db } from '@/mocks/db';
import { server } from '@/mocks/server';
import { renderRoute, signInDemo } from './render';

beforeAll(() => {
  Element.prototype.scrollIntoView = () => undefined;
});

it('opens the settings a link names, not always the profile', async () => {
  signInDemo();
  const { router } = renderRoute('/settings#gmail');
  expect(await screen.findByRole('heading', { name: 'Gmail for applications' })).toBeInTheDocument();
  await router.navigate('/settings#preferences');
  expect(await screen.findByRole('heading', { name: 'Search preferences' })).toBeInTheDocument();
});

it('says that Gmail is connected when Google sends the person back', async () => {
  signInDemo();
  const { router } = renderRoute('/settings?gmail=linked');
  expect(await screen.findByText(/Gmail connected\./)).toBeInTheDocument();
  expect(screen.getByRole('heading', { name: 'Gmail for applications' })).toBeInTheDocument();
  await waitFor(() => {
    expect(router.state.location.search).toBe('?tab=connections');
  });
});

it('asks before unsaved alert settings are lost, and lets go when told to', async () => {
  signInDemo();
  const user = userEvent.setup();
  const { router } = renderRoute('/settings?tab=notifications');
  await user.click(await screen.findByRole('switch', { name: 'Send a daily digest' }));
  expect(screen.getByText('Unsaved changes')).toBeInTheDocument();
  void router.navigate('/help');
  await user.click(await screen.findByRole('button', { name: 'Keep editing' }));
  expect(router.state.location.pathname).toBe('/settings');
  expect(screen.getByText('Unsaved changes')).toBeInTheDocument();
  await user.click(screen.getByRole('tab', { name: 'Profile' }));
  await user.click(await screen.findByRole('button', { name: 'Leave' }));
  expect(await screen.findByRole('heading', { name: 'Account' })).toBeInTheDocument();
});

it('reaches earlier chats on a phone, and asks a failed question again', async () => {
  signInDemo();
  const user = userEvent.setup();
  const { router } = renderRoute('/copilot');
  await user.click(await screen.findByRole('button', { name: 'Chats' }));
  const sheet = await screen.findByRole('dialog', { name: 'Conversations' });
  const [first] = await within(sheet).findAllByRole('link');
  await user.click(first!);
  await waitFor(() => {
    expect(router.state.location.pathname).toMatch(/^\/copilot\/.+/);
  });
  expect(screen.queryByRole('dialog', { name: 'Conversations' })).not.toBeInTheDocument();

  let asked = 0;
  server.use(
    http.post('*/api/agent/:id/messages', () => {
      asked++;
      return HttpResponse.json({ title: 'Down' }, { status: 500 });
    }),
  );
  await user.type(screen.getByLabelText('Message the copilot'), 'Any new jobs?{Enter}');
  await user.click(await screen.findByRole('button', { name: 'Try again' }));
  await waitFor(() => {
    expect(asked).toBeGreaterThan(1);
  });
  expect(screen.getAllByText('Any new jobs?')).toHaveLength(1);
});

it('skips an application only once Undo has gone, and lists withdrawn ones in the tracker', async () => {
  signInDemo();
  const user = userEvent.setup();
  const { router } = renderRoute('/applications?tab=queue');
  const before = [...db.applications.values()].filter((a) => a.status === 'PROPOSED').length;
  await user.click((await screen.findAllByRole('button', { name: 'Skip' }))[0]!);
  expect(screen.getAllByRole('button', { name: 'Skip' })).toHaveLength(before - 1);
  await user.click(screen.getByRole('button', { name: 'Undo' }));
  expect(screen.getAllByRole('button', { name: 'Skip' })).toHaveLength(before);
  expect([...db.applications.values()].filter((a) => a.status === 'PROPOSED')).toHaveLength(before);

  await user.click(screen.getAllByRole('button', { name: 'Skip' })[0]!);
  await user.click(screen.getByRole('button', { name: 'Close' }));
  await waitFor(() => {
    expect([...db.applications.values()].filter((a) => a.status === 'PROPOSED')).toHaveLength(before - 1);
  });
  await router.navigate('/applications?tab=tracker');
  expect(await screen.findByTestId('column-WITHDRAWN')).toBeInTheDocument();
});

it('brings a removed CV back with Undo, in its place', async () => {
  saveResume(sampleResume());
  const [only] = listVersions();
  const removed = await removeVersion(only!.id);
  expect(listVersions()[0]?.resume).toBeNull();
  await removed?.undo();
  expect(listVersions()[0]?.resume?.name).toBe(sampleResume().name);
});

it('leaves the page alone when a letter is pressed in front of a dialog', async () => {
  signInDemo();
  saveResume(sampleResume('TECH'));
  const user = userEvent.setup();
  const { router } = renderRoute('/cv');
  await user.click(await screen.findByRole('button', { name: 'Add a CV' }));
  (document.activeElement as HTMLElement).blur();
  await user.keyboard('n');
  expect(router.state.location.pathname).toBe('/cv');
});

it('names a job in the browser tab', async () => {
  signInDemo();
  const { router, container } = renderRoute('/matches?band=ALL');
  await screen.findAllByRole('heading', { level: 3 });
  const link = container.querySelector('h3 a[href*="/postings/"]');
  const title = link?.textContent ?? '';
  await router.navigate(link?.getAttribute('href') ?? '/');
  await waitFor(() => {
    expect(document.title).toContain(title);
  });
});

it('loads the page again once when a new release took the old files away', () => {
  sessionStorage.clear();
  const reload = vi.fn();
  const stop = reloadOnNewRelease(reload);
  const missing = () => window.dispatchEvent(new Event('vite:preloadError', { cancelable: true }));
  expect(missing()).toBe(false);
  expect(missing()).toBe(true);
  expect(reload).toHaveBeenCalledTimes(1);
  stop();
});

it('clears every half-written form on sign-out and nothing else', () => {
  sessionStorage.setItem('jobradar.draft.copilot', '"hello"');
  sessionStorage.setItem('jobradar.draft.onboarding.headerForm', '{}');
  sessionStorage.setItem('jobradar.splash', 'seen');
  clearDrafts();
  expect(sessionStorage.getItem('jobradar.draft.copilot')).toBeNull();
  expect(sessionStorage.getItem('jobradar.draft.onboarding.headerForm')).toBeNull();
  expect(sessionStorage.getItem('jobradar.splash')).toBe('seen');
});

it('takes a link copied without https:// and leaves other text alone', () => {
  expect(withScheme('wuzzuf.net/jobs/p/abc')).toBe('https://wuzzuf.net/jobs/p/abc');
  expect(withScheme('www.example.com')).toBe('https://www.example.com');
  expect(withScheme('https://a.com')).toBe('https://a.com');
  expect(withScheme('javascript:alert(1)')).toBe('javascript:alert(1)');
  expect(withScheme('hr@example.com')).toBe('hr@example.com');
  expect(withScheme('not a link')).toBe('not a link');
});

it('writes applications as a table no spreadsheet runs as a formula', () => {
  const csv = applicationsCsv([
    {
      id: '1',
      postingId: 'p',
      status: 'SENT',
      createdAt: '2026-12-01T10:00:00Z',
      postingTitle: '=HYPERLINK("x")',
      companyName: 'Acme, "Cairo"',
    },
  ]);
  expect(csv).toContain(`"'=HYPERLINK(""x"")","Acme, ""Cairo""","SENT"`);
});

it('counts one of a thing as one', async () => {
  signInDemo();
  server.use(
    http.get('*/api/applications/follow-ups/due', () =>
      HttpResponse.json([
        { id: 'f', applicationId: 'a', status: 'DUE', dueAt: '2026-12-01T00:00:00Z', daysSinceSent: 1 },
      ]),
    ),
  );
  renderRoute('/applications?tab=followUps');
  expect(await screen.findByText('Sent 1 day ago')).toBeInTheDocument();
});
