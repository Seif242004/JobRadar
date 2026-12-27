import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import type { Overview } from '@/api/admin';
import type { Source } from '@/api/ingestion';
import { groupOf, problems } from '@/features/admin/health';
import { db } from '@/mocks/db';
import { seedSources } from '@/mocks/seed';
import { server } from '@/mocks/server';
import { renderRoute, signInDemo } from './render';

const missing = () =>
  HttpResponse.json({ type: 'about:blank', title: 'Not found', status: 404 }, { status: 404 });

describe('admin page', () => {
  it('is one tap away for an admin and not offered to anyone else', async () => {
    signInDemo();
    renderRoute('/');
    expect(await screen.findByRole('link', { name: 'Admin' })).toHaveAttribute('href', '/admin');
  });

  it('is not in the menu of someone who is not an admin', async () => {
    signInDemo();
    for (const u of db.users.values()) u.roles = ['USER'];
    renderRoute('/');
    await screen.findByRole('link', { name: 'Settings' });
    expect(screen.queryByRole('link', { name: 'Admin' })).not.toBeInTheDocument();
  });

  it('sums up people, jobs, sources and storage', async () => {
    signInDemo();
    renderRoute('/admin');
    expect(await screen.findByText('98 of 500 MB')).toBeInTheDocument();
    expect(screen.getByRole('meter', { name: 'How full the database is' })).toHaveAttribute(
      'aria-valuenow',
      '20',
    );
    expect(screen.getByRole('link', { name: /People/ })).toHaveAttribute('href', '/admin/people');
    expect(screen.getByText('Everything is running. Nothing needs you.')).toBeInTheDocument();
  });

  it('still works with a server that has no counts yet', async () => {
    signInDemo();
    server.use(
      http.get('/api/admin/overview', missing),
      http.get('/api/sources/stats', missing),
      http.get('/api/admin/people', missing),
    );
    renderRoute('/admin');
    expect(await screen.findByText(/appear once the server runs its new version/)).toBeInTheDocument();
    expect(screen.getByText('Sources on')).toBeInTheDocument();
  });

  it('finds a person by name', async () => {
    signInDemo();
    const user = userEvent.setup();
    renderRoute('/admin/people');
    expect(await screen.findByText('Omar Hassan')).toBeInTheDocument();
    await user.type(screen.getByLabelText('Find someone'), 'mariam');
    await waitFor(() => {
      expect(screen.queryByText('Omar Hassan')).not.toBeInTheDocument();
    });
    expect(screen.getByText('mariam.adel@example.com')).toBeInTheDocument();
  });

  it('makes several invites at once and copies every link', async () => {
    const user = userEvent.setup();
    signInDemo();
    const before = db.invites.length;
    renderRoute('/admin/invites');
    await user.selectOptions(await screen.findByLabelText('How many'), '5');
    await user.click(screen.getByRole('button', { name: 'Create 5 codes' }));
    expect(await screen.findByText('5 codes are ready. Each lets one person in.')).toBeInTheDocument();
    expect(db.invites).toHaveLength(before + 5);
    await user.click(screen.getByRole('button', { name: 'Copy all links' }));
    const copied = await navigator.clipboard.readText();
    expect(copied.split('\n')).toHaveLength(5);
    expect(copied).toContain('join?invite=');
  });

  it('turns every paused source back on', async () => {
    const user = userEvent.setup();
    signInDemo();
    for (const s of db.sources.slice(0, 2))
      Object.assign(s, { paused: true, health: 'PAUSED', enabled: false });
    renderRoute('/admin/sources');
    await user.click(await screen.findByRole('button', { name: 'Turn all 2 back on' }));
    await waitFor(() => {
      expect(db.sources.some((s) => s.paused)).toBe(false);
    });
    expect(await screen.findByText('All sources are on.')).toBeInTheDocument();
  });

  it('finds a source inside a closed group', async () => {
    const user = userEvent.setup();
    signInDemo();
    renderRoute('/admin/sources');
    const section = await screen.findByRole('region', { name: 'Job sources' });
    await user.type(within(section).getByLabelText('Find a source'), 'instabug');
    expect(within(section).getByRole('switch', { name: /Instabug/ })).toBeVisible();
    expect(within(section).queryByText('Bayt · egypt-uae-tech')).not.toBeInTheDocument();
  });
});

describe('what needs a look', () => {
  const overview: Overview = {
    people: 3,
    seenThisWeek: 2,
    joinedThisWeek: 0,
    openInvites: 0,
    databaseBytes: 450,
    databaseLimitBytes: 500,
    serverStartedAt: new Date().toISOString(),
  };
  const hoursAgo = (h: number) => new Date(Date.now() - h * 3_600_000).toISOString();

  it('names a stopped refresh, failing sources and a filling database', () => {
    const failing = seedSources().map((s): Source => ({ ...s, health: 'FAILING' }));
    const found = problems(
      failing,
      { lastRefreshAt: hoursAgo(5), openJobs: 0, newToday: 0, sources: [] },
      overview,
    );
    expect(found[0]).toContain('for 5 h');
    expect(found[1]).toMatch(/^7 failed .*\+\d/);
    expect(found[2]).toBe('The database is 90% full.');
  });

  it('puts a paused source under paused whatever its last read said', () => {
    const [s] = seedSources();
    expect(groupOf({ ...s!, paused: true, health: 'FAILING' })).toBe('paused');
  });
});
