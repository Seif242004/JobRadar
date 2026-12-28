import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { session } from '@/lib/http/session';
import { mockConfig } from '@/mocks/config';
import { db } from '@/mocks/db';
import { server } from '@/mocks/server';
import { SSE_HEADERS, sseFrame } from '@/mocks/util';
import { renderRoute, signInDemo } from './render';

describe('sign in', () => {
  it('sends a guest to sign-in and lands on the radar after signing in', async () => {
    const user = userEvent.setup();
    const { router } = renderRoute('/matches');
    expect(await screen.findByRole('heading', { name: 'Sign in to JobRadar' })).toBeInTheDocument();
    expect(router.state.location.search).toContain('next=%2Fmatches');

    await user.type(screen.getByLabelText('Email'), 'demo@example.com');
    await user.type(screen.getByLabelText('Password'), 'radar-demo-2027');
    await user.click(screen.getByRole('button', { name: 'Sign in' }));

    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/matches');
    });
    expect(session.isSignedIn).toBe(true);
    expect(localStorage.getItem('jobradar.refreshToken')).toMatch(/^mock-refresh\./);
  });

  it('explains a rejected sign-in', async () => {
    const user = userEvent.setup();
    renderRoute('/sign-in');
    await user.type(await screen.findByLabelText('Email'), 'demo@example.com');
    await user.type(screen.getByLabelText('Password'), 'not-the-password');
    server.use(
      http.post('/api/auth/login', () =>
        HttpResponse.json(
          {
            type: 'https://jobradar.dev/problems/bad-credentials',
            title: 'Wrong email or password.',
            status: 401,
          },
          { status: 401 },
        ),
      ),
    );
    await user.click(screen.getByRole('button', { name: 'Sign in' }));
    expect(await screen.findByText('That email and password do not match an account.')).toBeInTheDocument();
    expect(session.isSignedIn).toBe(false);
  });

  it('restores the session from the refresh token after a reload', async () => {
    localStorage.setItem('jobradar.refreshToken', 'mock-refresh.unknown.token');
    renderRoute('/');
    expect(await screen.findByRole('heading', { name: 'Radar' })).toBeInTheDocument();
    expect(session.isSignedIn).toBe(true);
  });
});

describe('radar', () => {
  it('draws every match as a button and shows the picked job under the scope', async () => {
    const user = userEvent.setup();
    signInDemo();
    renderRoute('/');
    const scope = await screen.findByRole('group', { name: /^Radar of \d+ matches/ });
    expect(await screen.findByTestId('radar-svg')).toBeInTheDocument();
    const blips = await within(scope).findAllByRole('button');
    expect(blips.length).toBeGreaterThan(5);
    expect(blips[0]).toHaveAccessibleName(/ at .+, (Top|Good|Possible) match, /);
    // The best fit is picked first; tapping another dot picks its card in the row under the scope.
    expect(screen.getByRole('article', { name: 'Picked job' })).toBeInTheDocument();
    const target = blips[blips.length - 1]!;
    await user.click(target);
    expect(target).toHaveAttribute('aria-pressed', 'true');
    const title = (target.getAttribute('aria-label') ?? '').split(' at ')[0] ?? '';
    const picked = screen.getByRole('article', { name: 'Picked job' });
    expect(within(picked).getByRole('heading', { name: title })).toBeInTheDocument();
    expect(screen.getByRole('list', { name: 'At a glance' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /Top matches/ })).toHaveAttribute('href', '/matches?band=TOP');
  });

  it('keeps Just in to three short cards and sends the rest to Matches', async () => {
    signInDemo();
    renderRoute('/');
    const section = (await screen.findByRole('heading', { name: 'Just in' })).closest('section')!;
    const cards = within(section).getAllByRole('listitem');
    expect(cards.length).toBeGreaterThan(0);
    expect(cards.length).toBeLessThanOrEqual(3);
    expect(within(section).getByRole('link', { name: 'See more in Matches' })).toHaveAttribute(
      'href',
      '/matches?band=ALL&days=1',
    );
  });

  it('sends a new account to the onboarding wizard', async () => {
    const user = userEvent.setup();
    const { router } = renderRoute('/join');
    await user.type(await screen.findByLabelText('Your name'), 'New Student');
    await user.type(screen.getByLabelText('Email'), 'new@example.com');
    await user.type(screen.getByLabelText('Password'), 'a-long-password');
    await user.click(screen.getByRole('button', { name: 'Create account' }));
    expect(await screen.findByRole('heading', { name: 'Add your CV' })).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/welcome');
    // The first step offers the template, and starting from it keeps the CV in this browser.
    await user.click(screen.getByRole('button', { name: 'Start from the template' }));
    expect(await screen.findByRole('heading', { name: 'Your CV is in' })).toBeInTheDocument();
    expect(
      screen.getByRole('button', { name: /Use .* for matching|Matching uses every line/ }),
    ).toBeDisabled();
    expect(localStorage.getItem('jobradar.resume.v1')).toContain('Nour Hassan');
  });
});

describe('matches', () => {
  it('pages through a fit level and switches levels with the tabs', async () => {
    signInDemo();
    const user = userEvent.setup();
    const { router } = renderRoute('/matches');
    const tabs = await screen.findByRole('tablist');
    const hot = within(tabs).getByRole('tab', { name: /Top match/ });
    expect(hot).toHaveAttribute('aria-selected', 'true');

    await user.click(within(tabs).getByRole('tab', { name: /Good match/ }));
    await waitFor(() => {
      expect(router.state.location.search).toContain('band=GOOD');
    });
    expect(within(tabs).getByRole('tab', { name: /Good match/ })).toHaveAttribute('aria-selected', 'true');
    const panel = screen.getByRole('tabpanel');
    expect(await within(panel).findAllByRole('link')).not.toHaveLength(0);
  });

  it('opens on the best fit level that has matches when there are no top matches', async () => {
    signInDemo();
    server.use(
      http.get('/api/matches/stats', () =>
        HttpResponse.json({
          perBand: { HOT: 0, WARM: 2, BACKLOG: 0, DEADLINE: 1 },
          perFit: { TOP: 0, GOOD: 0, POSSIBLE: 3 },
          newHotToday: 0,
          total: 3,
        }),
      ),
    );
    const { router } = renderRoute('/matches');
    // The tab lands in the URL first and the tabs render again from it, so both are checked together.
    await waitFor(() => {
      expect(router.state.location.search).toContain('band=POSSIBLE');
      const tabs = screen.getByRole('tablist');
      expect(within(tabs).getByRole('tab', { name: /Possible match/ })).toHaveAttribute(
        'aria-selected',
        'true',
      );
    });
  });

  it('opens on every match when the server sends no fit counts', async () => {
    signInDemo();
    server.use(
      http.get('/api/matches/stats', () =>
        HttpResponse.json({ perBand: { HOT: 0, WARM: 2 }, newHotToday: 0, total: 2 }),
      ),
    );
    const { router } = renderRoute('/matches');
    await waitFor(() => {
      expect(router.state.location.search).toContain('band=ALL');
    });
  });
});

/** The card around a job's title link: the link covers the card but only holds the title. */
function rowOf(link: HTMLElement): HTMLElement {
  const row = link.closest('li');
  if (!row) throw new Error('no list item around the link');
  return row;
}

describe('match filters', () => {
  it('lists internships and working-student jobs from every band with one tap', async () => {
    signInDemo();
    const user = userEvent.setup();
    const { router } = renderRoute('/matches');
    // Tests run at phone width, where the quick picks are chips in a sideways strip.
    await user.click(await screen.findByRole('button', { name: 'Internships' }));
    await waitFor(() => {
      const sp = new URLSearchParams(router.state.location.search);
      expect(sp.get('band')).toBe('ALL');
      expect(sp.get('kind')).toBe('INTERNSHIP,WORKING_STUDENT');
    });
    const panel = screen.getByRole('tabpanel');
    expect(
      await within(panel).findByRole('link', { name: /Working Student, Backend \(Java\)/ }),
    ).toBeInTheDocument();
    expect(within(panel).queryByRole('link', { name: /Senior Backend Engineer/ })).not.toBeInTheDocument();
    expect(within(panel).queryByRole('link', { name: /Graduate Program/i })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Internships' })).toHaveAttribute('aria-pressed', 'true');
  });

  it('filters by country and can keep remote jobs in', async () => {
    signInDemo();
    const user = userEvent.setup();
    const { router } = renderRoute('/matches?band=ALL');
    // On a phone the full filters open in a bottom sheet.
    await user.click(await screen.findByRole('button', { name: 'Filters' }));
    const sheet = await screen.findByRole('dialog', { name: 'Filter matches' });
    const country = within(sheet).getByLabelText('Country');
    await waitFor(() => {
      expect(within(country).getByRole('option', { name: /^Germany \(\d+\)$/ })).toBeInTheDocument();
    });
    await user.selectOptions(country, 'Germany');
    await waitFor(() => {
      expect(router.state.location.search).toContain('country=Germany');
    });
    const panel = screen.getByRole('tabpanel');
    await waitFor(() => {
      const links = within(panel).getAllByRole('link');
      expect(links.length).toBeGreaterThan(0);
      for (const link of links) expect(rowOf(link)).toHaveTextContent(/Germany/);
    });
    await user.click(within(sheet).getByLabelText('Also show remote jobs'));
    expect(
      await within(panel).findByRole('link', { name: /Part-time Frontend Developer/ }),
    ).toBeInTheDocument();
  });

  it('tags each row with its job type and pay, and offers every band when a filtered band is empty', async () => {
    signInDemo();
    const user = userEvent.setup();
    const { router } = renderRoute('/matches?band=DEADLINE&kind=GRADUATE_PROGRAM');
    expect(
      await screen.findByText('Nothing fits all of these filters. Loosen one and look again.'),
    ).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Search all matches' }));
    await waitFor(() => {
      expect(router.state.location.search).toContain('band=ALL');
    });
    const row = rowOf(
      await within(screen.getByRole('tabpanel')).findByRole('link', {
        name: /Graduate Programme, Software Engineering/,
      }),
    );
    expect(within(row).getByText('Graduate program')).toBeInTheDocument();
    expect(within(row).getByText('Entry level')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Filters (1)' }));
    const sheet = await screen.findByRole('dialog', { name: 'Filter matches' });
    await user.click(within(sheet).getAllByRole('button', { name: 'Clear filters' })[0]!);
    await waitFor(() => {
      expect(router.state.location.search).not.toContain('kind=');
    });
  });

  it('shows the pay when a posting publishes it', async () => {
    signInDemo();
    renderRoute('/matches?band=ALL&salary=1');
    const panel = await screen.findByRole('tabpanel');
    const row = rowOf(
      await within(panel).findByRole('link', { name: /Software Engineering Intern, Summer 2027/ }),
    );
    expect(within(row).getByText('Pays EGP 9,000 per month')).toBeInTheDocument();
    expect(within(panel).queryByRole('link', { name: /Mid-level QA Engineer/ })).not.toBeInTheDocument();
  });
});

describe('copilot', () => {
  it('streams a reply with a tool-call card and ends with the answer', async () => {
    signInDemo();
    const user = userEvent.setup();
    const { router } = renderRoute('/copilot');
    const input = await screen.findByLabelText('Message the copilot');
    await user.type(input, 'Which hot postings fit me?');
    await user.click(screen.getByRole('button', { name: 'Send' }));

    // As the stream ends the page moves to the conversation's URL and renders the saved thread, which
    // swaps each node for an identical one; retrying checks look at whatever is on screen at the end.
    await waitFor(() => {
      expect(router.state.location.pathname).toMatch(/^\/copilot\/.+/);
      expect(screen.getByText('Searched postings')).toBeInTheDocument();
      expect(screen.getByText(/Here are the three I would look at today/)).toBeInTheDocument();
      expect(screen.getByRole('button', { name: 'Send' })).toBeInTheDocument();
    });
    const convo = [...db.conversations.values()].find((c) =>
      c.messages.some((m) => m.content === 'Which hot postings fit me?'),
    );
    expect(convo?.messages.at(-1)?.toolCalls[0]?.name).toBe('search_postings');
  });

  it('keeps streaming the first answer of a new chat while the address changes', async () => {
    // With a real delay between tokens the move to /copilot/:id used to stop the first answer.
    const before = mockConfig.tokenDelayMs;
    mockConfig.tokenDelayMs = 15;
    try {
      signInDemo();
      const user = userEvent.setup();
      const { router } = renderRoute('/copilot');
      await user.type(await screen.findByLabelText('Message the copilot'), 'Which hot postings fit me?');
      await user.click(screen.getByRole('button', { name: 'Send' }));
      await waitFor(
        () => {
          expect(router.state.location.pathname).toMatch(/^\/copilot\/.+/);
          expect(screen.getByText(/Here are the three I would look at today/)).toBeInTheDocument();
        },
        { timeout: 8000 },
      );
      expect(screen.queryByText('Stopped.')).not.toBeInTheDocument();
    } finally {
      mockConfig.tokenDelayMs = before;
    }
  }, 15000);

  it('queues an application when asked, without applying', async () => {
    signInDemo();
    const user = userEvent.setup();
    const before = db.applications.filter((a) => a.status === 'PROPOSED').length;
    renderRoute('/copilot');
    await user.type(
      await screen.findByLabelText('Message the copilot'),
      'Propose an application for my best match',
    );
    await user.click(screen.getByRole('button', { name: 'Send' }));
    // The reply re-renders as the stream finishes, so look the link up again until it settles.
    await waitFor(() => {
      expect(screen.getByRole('link', { name: 'Review it in the queue' })).toBeInTheDocument();
    });
    expect(db.applications.filter((a) => a.status === 'PROPOSED')).toHaveLength(before + 1);
  });
});

describe('copilot without an AI model', () => {
  it.each([
    ['no-model-set-up', /no AI model is connected/],
    ['no-provider-available', /isn’t answering right now/],
  ])('says what is wrong instead of showing an error code: %s', async (slug, words) => {
    signInDemo();
    const user = userEvent.setup();
    server.use(
      http.post(
        '*/agent/:id/messages',
        () =>
          new HttpResponse(
            sseFrame('error', {
              type: `https://jobradar.dev/problems/${slug}`,
              title: 'No AI model is available right now',
              status: 503,
            }),
            { headers: SSE_HEADERS },
          ),
      ),
    );
    const { router } = renderRoute('/copilot');
    await user.type(await screen.findByLabelText('Message the copilot'), 'Which postings fit me?');
    await user.click(screen.getByRole('button', { name: 'Send' }));
    // The page moves to the new conversation's address meanwhile, so wait for the settled view.
    await waitFor(() => {
      expect(router.state.location.pathname).toMatch(/^\/copilot\/.+/);
      expect(screen.getByText(words)).toBeInTheDocument();
    });
  });
});

describe('posting detail', () => {
  it('explains the score and tailors a CV on request', async () => {
    signInDemo();
    const user = userEvent.setup();
    const posting = db.postings[3]!;
    const versionsBefore = db.cvVersions.length;
    renderRoute(`/postings/${posting.id}`);
    expect(await screen.findByRole('heading', { name: posting.title })).toBeInTheDocument();
    expect(await screen.findByRole('heading', { name: 'Why this score' })).toBeInTheDocument();
    expect(screen.getByText('Closeness to your CV')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Tailor CV' }));
    await waitFor(() => {
      expect(db.cvVersions).toHaveLength(versionsBefore + 1);
    });
  });

  it('opens the company site and tracks the application in one tap when the user comes back', async () => {
    signInDemo();
    const user = userEvent.setup();
    const posting = db.postings.find(
      (x) =>
        x.applyChannel !== 'EMAIL' &&
        x.applyUrl?.startsWith('https://') &&
        !db.applications.some((a) => a.postingId === x.id),
    )!;
    renderRoute(`/postings/${posting.id}`);
    const apply = await screen.findByRole('link', { name: /^Apply on / });
    expect(apply.getAttribute('href')).toBe(posting.applyUrl);
    expect(apply.getAttribute('target')).toBe('_blank');

    apply.addEventListener('click', (e) => {
      e.preventDefault(); // jsdom cannot open the other tab
    });
    await user.click(apply);
    expect(await screen.findByText(/^Did you send your application/)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Yes, track it' }));

    expect(await screen.findByText(/^Applied /)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Open in Applications' })).toBeInTheDocument();
    expect(db.applications.filter((a) => a.postingId === posting.id)).toEqual([
      expect.objectContaining({ status: 'APPLIED_MANUALLY' }),
    ]);
  });

  it('drafts the email for the review queue when a posting takes applications by email', async () => {
    signInDemo();
    const user = userEvent.setup();
    const posting = db.postings.find(
      (x) => x.applyChannel === 'EMAIL' && !db.applications.some((a) => a.postingId === x.id),
    )!;
    renderRoute(`/postings/${posting.id}`);
    await user.click(await screen.findByRole('button', { name: 'Draft the email' }));

    expect(await screen.findByRole('link', { name: 'Review the email' })).toBeInTheDocument();
    expect(db.applications.find((a) => a.postingId === posting.id)?.status).toBe('PROPOSED');
  });

  it('lists the addresses a posting gives for applying by email', async () => {
    signInDemo();
    const posting = db.postings.find((x) => x.title === 'Software Engineering Intern, Summer 2027')!;
    renderRoute(`/postings/${posting.id}`);
    expect(await screen.findByRole('heading', { name: 'Contact by email' })).toBeInTheDocument();
    const link = screen.getByRole('link', { name: 'internships@nilewave-payments.example.com' });
    expect(link.getAttribute('href')).toMatch(
      /^mailto:internships@nilewave-payments\.example\.com\?subject=Application%3A%20Software%20Engineering%20Intern/,
    );
  });
});

describe('notifications', () => {
  it('shows the unread count on the bell and clears it with mark all read', async () => {
    signInDemo();
    const user = userEvent.setup();
    renderRoute('/notifications');
    expect(await screen.findByRole('button', { name: 'Notifications, 2 unread' })).toBeInTheDocument();
    await user.click(await screen.findByRole('button', { name: 'Mark all read' }));
    expect(await screen.findByRole('button', { name: 'Notifications' })).toBeInTheDocument();
    expect(db.notifications.every((n) => n.readAt)).toBe(true);
  });
});

describe('job sources', () => {
  it('lists sources worst first and lets an admin pause one', async () => {
    signInDemo();
    const user = userEvent.setup();
    renderRoute('/admin/sources');
    const section = await screen.findByRole('region', { name: 'Job sources' });
    await user.click(await within(section).findByText('The site says no (1)'));
    const bayt = within(section).getByText('Bayt · egypt-uae-tech');
    // The rest wait in groups that open with a tap; one that a company closed says so.
    await user.click(within(section).getByText('Working (3)'));
    await user.click(within(section).getByText('Off (1)'));
    expect(within(section).getByText('The company closed this job board.')).toBeInTheDocument();
    expect(await within(section).findByText('51 open jobs, 9 new today')).toBeInTheDocument();
    expect(within(section).getByText('Site said no')).toBeInTheDocument();
    expect(within(section).getByText('Needs a free API key')).toBeInTheDocument();
    // The blocked source sits above the healthy ones.
    const names = within(section)
      .getAllByText(/ · /)
      .map((el) => el.textContent);
    expect(names.indexOf(bayt.textContent)).toBeLessThan(names.indexOf('Wuzzuf · egypt-tech'));

    await user.click(within(section).getByRole('switch', { name: 'Read Wuzzuf · egypt-tech' }));
    await waitFor(() => {
      expect(db.sources.find((s) => s.key === 'wuzzuf:egypt-tech')?.paused).toBe(true);
    });
    expect(await screen.findByText('Wuzzuf · egypt-tech is paused.')).toBeInTheDocument();
  });

  it('keeps the admin page away from someone who is not an admin', async () => {
    signInDemo();
    for (const u of db.users.values()) u.roles = ['USER'];
    renderRoute('/admin/sources');
    expect(await screen.findByText(/Only an admin/)).toBeInTheDocument();
    expect(screen.queryByRole('switch')).not.toBeInTheDocument();
  });

  it('lets an admin create, list and revoke invite codes', async () => {
    const user = userEvent.setup();
    signInDemo();
    renderRoute('/admin/invites');
    const list = await screen.findByRole('region', { name: 'Your codes' });
    expect(await within(list).findByText('K7QM-WX3P-9TRF-2HDN')).toBeInTheDocument();
    // Used and expired codes are listed but cannot be revoked.
    expect(within(list).getAllByRole('button', { name: 'Revoke' })).toHaveLength(1);

    await user.type(screen.getByLabelText('Only for this email (optional)'), 'new.person@example.com');
    await user.click(screen.getByRole('button', { name: 'Create code' }));
    const status = await screen.findByRole('status');
    const code = /[A-Z2-9]{4}(-[A-Z2-9]{4}){3}/.exec(status.textContent)?.[0];
    expect(code).toBeDefined();
    expect(await within(list).findByText(code!)).toBeInTheDocument();
    expect(db.invites[0]?.email).toBe('new.person@example.com');

    await user.click(within(list).getAllByRole('button', { name: 'Revoke' })[0]!);
    const dialog = await screen.findByRole('dialog', { name: `Revoke ${code}?` });
    await user.click(within(dialog).getByRole('button', { name: 'Revoke code' }));
    expect(await screen.findByText(`Code ${code} revoked.`)).toBeInTheDocument();
    await waitFor(() => {
      expect(within(list).queryByText(code!)).not.toBeInTheDocument();
    });
  });

  it('keeps invite codes away from someone who is not an admin', async () => {
    signInDemo();
    for (const u of db.users.values()) u.roles = ['USER'];
    renderRoute('/admin/invites');
    expect(
      await screen.findByText(/Only an admin of this JobRadar server can open this page/),
    ).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Create code' })).not.toBeInTheDocument();
  });

  it('changes the password from Settings and keeps this device signed in', async () => {
    const user = userEvent.setup();
    signInDemo();
    const before = session.refreshToken;
    renderRoute('/settings');
    const section = await screen.findByRole('region', { name: 'Password' });
    const submit = within(section).getByRole('button', { name: 'Change password' });

    await user.type(within(section).getByLabelText('Current password'), 'radar-demo-2027');
    await user.type(within(section).getByLabelText('New password'), 'a brand new passphrase');
    await user.type(within(section).getByLabelText('Type the new password again'), 'a brand new pass');
    await user.tab();
    expect(await within(section).findByText('The two new passwords do not match.')).toBeInTheDocument();
    expect(submit).toBeDisabled();

    await user.type(within(section).getByLabelText('Type the new password again'), 'phrase');
    await user.click(submit);
    expect(await screen.findByText('Password changed. Other devices are signed out.')).toBeInTheDocument();
    expect(session.isSignedIn).toBe(true);
    expect(session.refreshToken).not.toBe(before);
    expect(within(section).getByLabelText('Current password')).toHaveValue('');
  });

  it('shows a wrong current password next to its field', async () => {
    const user = userEvent.setup();
    signInDemo();
    renderRoute('/settings');
    const section = await screen.findByRole('region', { name: 'Password' });
    await user.type(within(section).getByLabelText('Current password'), 'not-my-password');
    await user.type(within(section).getByLabelText('New password'), 'a brand new passphrase');
    await user.type(within(section).getByLabelText('Type the new password again'), 'a brand new passphrase');
    server.use(
      http.post('/api/users/me/password', () =>
        HttpResponse.json(
          { type: 'https://jobradar.dev/problems/wrong-password', title: 'Wrong password', status: 400 },
          { status: 400 },
        ),
      ),
    );
    await user.click(within(section).getByRole('button', { name: 'Change password' }));
    expect(await within(section).findByText('That is not your current password.')).toBeInTheDocument();
    expect(session.isSignedIn).toBe(true);
  });

  it('shows where jobs come from in plain words in Settings', async () => {
    signInDemo();
    renderRoute('/settings?tab=search');
    const section = await screen.findByRole('region', { name: 'Companies you follow' });
    expect(await within(section).findByText('Wuzzuf')).toBeInTheDocument();
    expect(within(section).queryByRole('switch')).not.toBeInTheDocument();
  });
});

describe('add a job', () => {
  it('adds a shared link and opens the new posting', async () => {
    signInDemo();
    const user = userEvent.setup();
    const { router } = renderRoute(
      '/share?text=' + encodeURIComponent('Backend role https://careers.acme.example/jobs/42'),
    );
    expect(await screen.findByLabelText('Link to the job')).toHaveValue(
      'https://careers.acme.example/jobs/42',
    );
    await user.click(screen.getByRole('button', { name: 'Add to my radar' }));
    await waitFor(() => {
      expect(router.state.location.pathname).toMatch(/^\/postings\//);
    });
    expect(db.postings[0]?.sourceUrl).toBe('https://careers.acme.example/jobs/42');
  });

  it('asks for the pasted text when the link is from LinkedIn and keeps the link', async () => {
    signInDemo();
    const user = userEvent.setup();
    renderRoute(
      '/share?url=' + encodeURIComponent('https://www.linkedin.com/jobs/view/123') + '&title=Java%20Engineer',
    );
    expect(await screen.findByText(/LinkedIn does not let apps read its pages/)).toBeInTheDocument();
    expect(screen.getByLabelText('Job title (optional)')).toHaveValue('Java Engineer');
    await user.type(
      screen.getByLabelText('Job description'),
      'Java Engineer\nAcme, Cairo\nSpring Boot and Kafka.',
    );
    await user.click(screen.getByRole('button', { name: 'Add to my radar' }));
    await waitFor(() => {
      expect(db.postings[0]?.applyUrl).toBe('https://www.linkedin.com/jobs/view/123');
    });
    expect(db.postings[0]?.title).toBe('Java Engineer');
  });

  it('explains a link that is not a web address', async () => {
    signInDemo();
    const user = userEvent.setup();
    renderRoute('/share');
    await user.type(await screen.findByLabelText('Link to the job'), 'wuzzuf jobs');
    await user.click(screen.getByRole('button', { name: 'Add to my radar' }));
    expect(await screen.findByText(/should start with https:\/\//)).toBeInTheDocument();
  });
});

describe('track a company', () => {
  it('adds a careers page as a source and lists it', async () => {
    signInDemo();
    const user = userEvent.setup();
    renderRoute('/settings?tab=search');
    const section = await screen.findByRole('region', { name: 'Companies you follow' });
    await user.type(within(section).getByLabelText('Careers page link'), 'https://jobs.lever.co/swvl');
    await user.type(within(section).getByLabelText('Company name (optional)'), 'Swvl');
    await user.click(within(section).getByRole('button', { name: 'Track company' }));
    expect(
      await screen.findByText('Now tracking Swvl · Lever. Its jobs arrive within a few minutes.'),
    ).toBeInTheDocument();
    expect(await within(section).findByText('Swvl')).toBeInTheDocument();
  });

  it('explains a page with no job board it can read', async () => {
    signInDemo();
    const user = userEvent.setup();
    renderRoute('/settings?tab=search');
    const section = await screen.findByRole('region', { name: 'Companies you follow' });
    await user.type(within(section).getByLabelText('Careers page link'), 'https://acme.example/careers');
    await user.click(within(section).getByRole('button', { name: 'Track company' }));
    expect(
      await within(section).findByText(/does not use a job board JobRadar can read yet/),
    ).toBeInTheDocument();
    // The page still lists where to send a CV, so the address is offered instead.
    expect(within(section).getByRole('link', { name: 'careers@acme.example' })).toHaveAttribute(
      'href',
      'mailto:careers@acme.example',
    );
  });
});

describe('usability', () => {
  it('removes a channel only after the undo window, and Undo keeps it', async () => {
    const user = userEvent.setup();
    signInDemo();
    renderRoute('/settings?tab=notifications');
    const before = db.channels.length;
    const remove = await screen.findByRole('button', { name: 'Remove: Email' });
    await user.click(remove);
    expect(screen.queryByRole('button', { name: 'Remove: Email' })).not.toBeInTheDocument();
    await user.click(await screen.findByRole('button', { name: 'Undo' }));
    expect(await screen.findByRole('button', { name: 'Remove: Email' })).toBeInTheDocument();
    expect(db.channels).toHaveLength(before);
  });

  it('names the page in the browser tab', async () => {
    signInDemo();
    renderRoute('/help');
    expect(await screen.findByRole('heading', { name: 'How JobRadar works' })).toBeInTheDocument();
    await waitFor(() => {
      expect(document.title).toBe('How JobRadar works · JobRadar');
    });
  });

  it('jumps to a page with g then a letter, but not while typing', async () => {
    const user = userEvent.setup();
    signInDemo();
    const { router } = renderRoute('/help');
    await screen.findByRole('heading', { name: 'How JobRadar works' });
    await user.keyboard('gm');
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/matches');
    });
    await user.keyboard('n');
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/share');
    });
    const field = await screen.findByLabelText(/link/i);
    await user.click(field);
    await user.keyboard('gs');
    expect(router.state.location.pathname).toBe('/share');
  });

  it('says so when the browser goes offline', async () => {
    signInDemo();
    renderRoute('/help');
    await screen.findByRole('heading', { name: 'How JobRadar works' });
    Object.defineProperty(navigator, 'onLine', { configurable: true, get: () => false });
    window.dispatchEvent(new Event('offline'));
    expect(await screen.findByText(/You are offline/)).toBeInTheDocument();
    Object.defineProperty(navigator, 'onLine', { configurable: true, get: () => true });
    window.dispatchEvent(new Event('online'));
    await waitFor(() => {
      expect(screen.queryByText(/You are offline/)).not.toBeInTheDocument();
    });
  });

  it('lets people see the password they typed', async () => {
    const user = userEvent.setup();
    renderRoute('/sign-in');
    const box = await screen.findByLabelText('Password');
    await user.type(box, 'radar-demo-2027');
    expect(box).toHaveAttribute('type', 'password');
    await user.click(screen.getByRole('button', { name: 'Show password' }));
    expect(box).toHaveAttribute('type', 'text');
    await user.click(screen.getByRole('button', { name: 'Hide password' }));
    expect(box).toHaveAttribute('type', 'password');
  });
});
