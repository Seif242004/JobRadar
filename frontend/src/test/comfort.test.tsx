import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { Bullet } from '@/api/profile';
import { byRole } from '@/features/cv-studio/byRole';
import { applyTheme } from '@/lib/theme';
import { deviceZone } from '@/lib/time';
import { db } from '@/mocks/db';
import { server } from '@/mocks/server';
import { renderRoute, signInDemo } from './render';

describe('the bullet bank', () => {
  it('names a role once, above its bullets, in the order they come', () => {
    const b = (id: string, group: string | null) => ({ id, group }) as Bullet;
    expect(
      byRole([b('1', 'Valeo'), b('2', 'Fawry'), b('3', 'Valeo'), b('4', null)]).map((g) => [
        g.role,
        g.items.map((x) => x.id),
      ]),
    ).toEqual([
      ['Valeo', ['1', '3']],
      ['Fawry', ['2']],
      ['', ['4']],
    ]);
  });

  it('keeps moving and archiving in one menu, and moves inside the role', async () => {
    signInDemo();
    const user = userEvent.setup();
    renderRoute('/cv?tab=bullets');
    const experience = await screen.findByRole('region', { name: /^Experience/ });
    const first = within(experience).getAllByRole('listitem')[0];
    if (!first) throw new Error('no bullets');
    const text = first.textContent;
    await user.click(within(first).getByRole('button', { name: 'More for this bullet' }));
    expect(within(first).queryByRole('button', { name: 'Move up' })).toBeNull();
    await user.click(within(first).getByRole('button', { name: 'Move down' }));
    await waitFor(() => {
      expect(within(experience).getAllByRole('listitem')[1]?.textContent).toBe(text);
    });
  });
});

describe('forms', () => {
  it('puts the cursor in the first field that is wrong', async () => {
    const user = userEvent.setup();
    renderRoute('/sign-in');
    const email = await screen.findByLabelText('Email');
    await user.type(email, 'layla@example.com');
    await user.click(screen.getByRole('button', { name: 'Sign in' }));
    await waitFor(() => {
      expect(screen.getByLabelText('Password')).toHaveFocus();
    });
    expect(email).toHaveAttribute('autocapitalize', 'none');
  });

  it('offers email first when adding an alert channel, with the address filled in', async () => {
    signInDemo();
    server.use(http.get('*/api/channels', () => HttpResponse.json([])));
    renderRoute('/settings?tab=notifications');
    const address = await screen.findByLabelText('Email address');
    await waitFor(() => {
      expect((address as HTMLInputElement).value).toMatch(/@/);
    });
  });

  it('starts quiet hours in the zone the person is in', async () => {
    signInDemo();
    const saved = vi.fn();
    server.use(
      http.put('*/api/notifications/preferences', async ({ request }) => {
        const body = (await request.json()) as Record<string, unknown>;
        saved(body.timezone);
        return HttpResponse.json(body);
      }),
    );
    const user = userEvent.setup();
    renderRoute('/settings?tab=notifications');
    const quiet = await screen.findByRole('switch', { name: 'Use quiet hours' });
    if (quiet.getAttribute('aria-checked') === 'true') await user.click(quiet);
    await user.click(quiet);
    await user.click((await screen.findAllByRole('button', { name: 'Save' })).at(-1)!);
    await waitFor(() => {
      expect(saved).toHaveBeenCalledWith(deviceZone());
    });
  });
});

describe('moving between pages', () => {
  beforeEach(() => {
    signInDemo();
  });

  it('reads out the new page and moves the focus to it', async () => {
    const { router } = renderRoute('/');
    await screen.findByRole('heading', { level: 1, name: 'Radar' });
    await act(() => router.navigate('/applications?tab=tracker'));
    await screen.findByRole('heading', { level: 1, name: 'Applications' });
    await waitFor(() => {
      expect(document.getElementById('main')).toHaveFocus();
    });
    expect(screen.getByText('Applications', { selector: 'p[aria-live]' })).toBeInTheDocument();
  });

  it("gives the browser's own bars the colour of the theme", () => {
    const meta = document.createElement('meta');
    meta.name = 'theme-color';
    document.head.append(meta);
    applyTheme('light');
    expect(meta.content).toBe('#f6f6f7');
    applyTheme('dark');
    expect(meta.content).toBe('#0e0e10');
    meta.remove();
  });
});

describe('live alerts', () => {
  it('give their connection back when the tab is hidden, and catch up when it is seen again', async () => {
    signInDemo();
    let opened = 0;
    let closed = 0;
    let listed = 0;
    server.use(
      http.get('*/api/notifications/stream', ({ request }) => {
        opened++;
        request.signal.addEventListener('abort', () => closed++);
        return new HttpResponse(new ReadableStream(), { headers: { 'content-type': 'text/event-stream' } });
      }),
      http.get('*/api/notifications', () => {
        listed++;
        return HttpResponse.json({ items: [], nextCursor: null, unreadCount: 0 });
      }),
    );
    const look = (state: DocumentVisibilityState) => {
      Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => state });
      document.dispatchEvent(new Event('visibilitychange'));
    };
    vi.useFakeTimers({ shouldAdvanceTime: true });
    try {
      renderRoute('/notifications');
      await screen.findByRole('heading', { level: 1, name: 'Notifications' });
      await vi.advanceTimersByTimeAsync(3000);
      await waitFor(() => {
        expect(opened).toBe(1);
      });
      look('hidden');
      await vi.advanceTimersByTimeAsync(61_000);
      await waitFor(() => {
        expect(closed).toBe(1);
      });
      await vi.advanceTimersByTimeAsync(120_000);
      expect(opened).toBe(1);
      const before = listed;
      look('visible');
      await waitFor(() => {
        expect(opened).toBe(2);
      });
      await waitFor(() => {
        expect(listed).toBeGreaterThan(before);
      });
    } finally {
      vi.useRealTimers();
      Reflect.deleteProperty(document, 'visibilityState');
    }
  });
});

describe('the demo data', () => {
  it('has a student with bullets to make a CV from', () => {
    expect([...db.profiles.values()][0]?.bullets.length).toBeGreaterThan(5);
  });
});
