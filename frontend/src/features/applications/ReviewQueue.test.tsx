import { QueryClientProvider } from '@tanstack/react-query';
import { act, renderHook, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import type { ReactNode } from 'react';
import { describe, expect, it } from 'vitest';
import { db } from '@/mocks/db';
import { server } from '@/mocks/server';
import { renderWithProviders, signInDemo, testQueryClient } from '@/test/render';
import { ReviewQueue } from './ReviewQueue';
import { useBulkApprove } from './useBulkApprove';

const proposedIds = () => db.applications.filter((a) => a.status === 'PROPOSED').map((a) => a.id);

describe('ReviewQueue', () => {
  it('approves every selected application and empties the queue', async () => {
    signInDemo();
    const user = userEvent.setup();
    const approved: string[] = [];
    server.events.on('request:start', ({ request }) => {
      const m = /\/api\/applications\/([^/]+)\/approve$/.exec(new URL(request.url).pathname);
      if (m?.[1]) approved.push(m[1]);
    });
    const ids = proposedIds();
    renderWithProviders(<ReviewQueue />);

    expect(await screen.findByText('2 of 10 approvals used today')).toBeInTheDocument();
    const list = screen.getByRole('list');
    expect(within(list).getAllByRole('checkbox')).toHaveLength(ids.length);

    await user.click(screen.getByRole('checkbox', { name: 'Select all' }));
    expect(screen.getByText(`${String(ids.length)} selected`)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Approve selected' }));

    expect(await screen.findByText(`Approved ${String(ids.length)}.`)).toBeInTheDocument();
    expect(approved).toEqual(ids);
    expect(proposedIds()).toEqual([]);
    server.events.removeAllListeners();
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

  it('blocks a selection larger than what is left of the daily cap', async () => {
    db.approvedToday = 8; // cap 10: two approvals left, four proposed
    signInDemo();
    const user = userEvent.setup();
    renderWithProviders(<ReviewQueue />);
    await screen.findByText('8 of 10 approvals used today');
    await user.click(screen.getByRole('checkbox', { name: 'Select all' }));
    expect(screen.getByRole('alert')).toHaveTextContent('Only 2 approvals left today');
    expect(screen.getByRole('button', { name: 'Approve selected' })).toBeDisabled();
  });
});

describe('useBulkApprove', () => {
  it('approves one at a time and stops at the first daily-cap-reached answer', async () => {
    signInDemo();
    let calls = 0;
    server.use(
      http.post('/api/applications/:id/approve', ({ params }) => {
        calls += 1;
        if (calls === 1)
          return HttpResponse.json({
            ...db.applications.find((a) => a.id === params.id),
            status: 'APPROVED',
          });
        return HttpResponse.json(
          {
            type: 'https://jobradar.dev/problems/daily-cap-reached',
            title: 'Cap',
            status: 409,
            detail: 'Daily cap reached.',
          },
          { status: 409 },
        );
      }),
    );
    const queryClient = testQueryClient();
    const wrapper = ({ children }: { children: ReactNode }) => (
      <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
    );
    const { result } = renderHook(() => useBulkApprove(), { wrapper });
    const ids = proposedIds();
    let outcome: Awaited<ReturnType<typeof result.current.run>> | undefined;
    await act(async () => {
      outcome = await result.current.run(ids);
    });
    expect(calls).toBe(2);
    expect(outcome?.approved).toEqual([ids[0]]);
    expect(outcome?.failed.map((f) => f.id)).toEqual(ids.slice(1));
    expect(outcome?.failed[0]?.reason).toBe('Daily cap reached.');
    await waitFor(() => {
      expect(result.current.progress).toBeNull();
    });
  });
});
