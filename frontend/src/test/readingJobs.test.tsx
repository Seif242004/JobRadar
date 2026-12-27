import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, expect, it, vi } from 'vitest';
import { matchingApi } from '@/api/matching';
import { deadlineEvent } from '@/features/posting/calendar';
import { neighbours, rememberJobs, rememberPlace } from '@/features/posting/trail';
import { renderRoute, signInDemo } from './render';

afterEach(() => {
  vi.restoreAllMocks();
});

it('knows the jobs around one only on the page it was opened from', () => {
  rememberPlace('/matches?band=TOP');
  rememberJobs('/matches?band=TOP', ['a', 'b', 'b', 'c']);
  rememberPlace('/postings/b');
  expect(neighbours('b')).toEqual({ prev: 'a', next: 'c', at: 2, of: 3 });
  expect(neighbours('c')).toEqual({ prev: 'b', next: undefined, at: 3, of: 3 });
  expect(neighbours('z')).toBeNull();
  rememberPlace('/applications?tab=tracker');
  expect(neighbours('b')).toBeNull();
});

it('goes from job to job in the order of the list, and back to the same filters', async () => {
  signInDemo();
  const user = userEvent.setup();
  const { router, container } = renderRoute('/matches?band=GOOD');
  await screen.findAllByRole('heading', { level: 3 });
  const links = [...container.querySelectorAll('h3 a[href*="/postings/"]')];
  const [first, second] = links.map((a) => a.getAttribute('href') ?? '');
  await router.navigate(first ?? '/');
  await user.click(await screen.findByRole('button', { name: 'Next job' }));
  await waitFor(() => {
    expect(router.state.location.pathname).toBe(second);
  });
  expect(first).not.toBe(second);
  await screen.findByText(/^2 of /);
  await user.click(screen.getByRole('link', { name: 'Back to matches' }));
  await waitFor(() => {
    expect(router.state.location.pathname + router.state.location.search).toBe('/matches?band=GOOD');
  });
});

it('takes a job that was applied to off its list, and marks it under All', async () => {
  signInDemo();
  const user = userEvent.setup();
  const { router, container } = renderRoute('/matches?band=TOP');
  await screen.findAllByRole('heading', { level: 3 });
  const card = container.querySelector('h3 a[href*="/postings/"]');
  const applied = card?.getAttribute('href') ?? '';
  const top = Number(within(screen.getByRole('tab', { name: /^Top match/ })).getByText(/^\d+$/).textContent);
  await router.navigate(applied);
  await user.click(await screen.findByRole('button', { name: 'I already applied' }));
  await user.click(await screen.findByRole('button', { name: 'Yes, track it' }));
  await screen.findByRole('link', { name: 'Open in Applications' });
  await router.navigate('/matches?band=TOP');
  await screen.findAllByRole('heading', { level: 3 });
  expect(await screen.findByRole('tab', { name: /^Top match/ })).toHaveTextContent(String(top - 1));
  expect(container.querySelector('h3 a[href*="/postings/"]')).not.toBeNull();
  expect(container.querySelector(`a[href="${applied}"]`)).toBeNull();
});

it('asks for no list again after a job is hidden', async () => {
  signInDemo();
  const user = userEvent.setup();
  renderRoute('/matches?band=ALL');
  await screen.findAllByRole('heading', { level: 3 });
  const list = vi.spyOn(matchingApi, 'list');
  const stats = vi.spyOn(matchingApi, 'stats');
  const [hide] = screen.getAllByRole('button', { name: /^Hide / });
  await user.click(hide as Element);
  await new Promise((done) => setTimeout(done, 1600));
  expect(list).not.toHaveBeenCalled();
  expect(stats).not.toHaveBeenCalled();
});

it('writes a deadline that a calendar can read', () => {
  const file = deadlineEvent(
    { id: 'j1', title: 'Intern, Backend; Java', companyName: 'Acme', deadline: '2027-01-14T21:59:00Z' },
    'https://example.com/postings/j1',
    new Date('2026-12-27T09:00:00Z'),
  );
  expect(file).toContain('DTSTART;VALUE=DATE:20270114\r\n');
  expect(file).toContain('DTEND;VALUE=DATE:20270115\r\n');
  expect(file).toContain('SUMMARY:Apply: Intern\\, Backend\\; Java\\, Acme\r\n');
  expect(file).toContain('DTSTAMP:20261227T090000Z');
});
