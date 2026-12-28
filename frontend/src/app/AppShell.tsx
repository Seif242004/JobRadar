import { useQuery, useQueryClient } from '@tanstack/react-query';
import { lazy, Suspense, useEffect, useRef } from 'react';
import { NavLink, Outlet, useLocation, useNavigate, useNavigation } from 'react-router';
import { CAREER_FIELDS } from '@/api/common';
import { identityApi, userSchema } from '@/api/identity';
import { FRESH_MS, fromOpening } from '@/api/opening';
import { qk } from '@/api/queryKeys';
import { Logo } from '@/components/domain/Logo';
import { Icon, type IconName } from '@/components/ui/Icon';
import { demoAs, demoField } from '@/features/auth/demo';
import { useShortcuts } from '@/features/help/shortcuts';
import { NotificationBell } from '@/features/notifications/NotificationBell';
import { rememberPlace } from '@/features/posting/trail';
import { useLiveNotifications } from '@/features/notifications/useLiveNotifications';
import { en } from '@/i18n/en';
import { cn } from '@/lib/cn';
import { useHideOnScroll } from '@/lib/useHideOnScroll';
import { setBadge } from '@/lib/appBadge';
import { clearDrafts } from '@/lib/useDraft';
import { clearSavedFilters } from '@/features/matches/savedFilters';
import { useOnline } from '@/lib/useOnline';
import { useViewportLift } from '@/lib/useViewportLift';
import { useFirstRunTour, useTourOpen } from '@/features/tour/tourStore';
import { AccountMenu } from './AccountMenu';
import { ErrorBoundary } from './ErrorBoundary';
import { PageAnnouncer } from './PageAnnouncer';

interface NavItem {
  to: string;
  label: string;
  icon: IconName;
  mobile: boolean;
  /** A shorter label for the five-wide bar on a phone, where the full one would be cut off. */
  short?: string;
  /** Anchor for the guided tour. */
  tour?: string;
}

const NAV: NavItem[] = [
  { to: '/', tour: 'radar', label: en.nav.radar, icon: 'radar', mobile: true },
  { to: '/matches', tour: 'matches', label: en.nav.matches, icon: 'list', mobile: true },
  {
    to: '/applications',
    tour: 'applications',
    label: en.nav.applications,
    icon: 'briefcase',
    mobile: true,
  },
  { to: '/cv', tour: 'cv', label: en.nav.cv, short: en.nav.short.cv, icon: 'file', mobile: true },
  { to: '/copilot', tour: 'copilot', label: en.nav.copilot, icon: 'chat', mobile: true },
  { to: '/settings', label: en.nav.settings, icon: 'gear', mobile: false },
];

/** Only for the people who run this server. */
const ADMIN_ITEM: NavItem = { to: '/admin', label: en.nav.admin, icon: 'shield', mobile: false };

// Seen once, or when asked for from Help: its code and words come only then.
const GuidedTour = lazy(() => import('@/features/tour/GuidedTour').then((m) => ({ default: m.GuidedTour })));

const MOCK = import.meta.env.VITE_API_MOCK === 'true';

/** The first part of a path: "/copilot/abc" is in "/copilot". */
const section = (pathname: string) => `/${pathname.split('/')[1] ?? ''}`;

export function AppShell() {
  const tourOpen = useTourOpen();
  const location = useLocation();
  const navigation = useNavigation();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const me = useQuery({
    queryKey: qk.me,
    queryFn: ({ signal }) => fromOpening('me', userSchema, () => identityApi.me(signal)),
    staleTime: FRESH_MS.me,
  });
  useLiveNotifications();
  const path = location.pathname + location.search;
  useEffect(() => {
    rememberPlace(path);
  }, [path]);
  const onboarding = location.pathname.startsWith('/welcome');
  const online = useOnline();
  useShortcuts(!onboarding);
  useFirstRunTour(!onboarding);
  const chrome = useRef<HTMLDivElement>(null);
  const barHidden = useHideOnScroll(!onboarding);
  useViewportLift(!onboarding);
  // Bars that stick above the bottom bar (Apply, Save settings) follow it down when it tucks away.
  useEffect(() => {
    const root = document.documentElement;
    if (barHidden) root.style.setProperty('--bar-h', 'var(--vv-lift, 0px)');
    else root.style.removeProperty('--bar-h');
  }, [barHidden]);

  // Things that stick while the page scrolls (CV studio's Edit/Preview switch) sit under this block,
  // whose height changes with the demo banner and the phone's status bar.
  useEffect(() => {
    const el = chrome.current;
    if (!el) return;
    const root = document.documentElement;
    const ro = new ResizeObserver(() => root.style.setProperty('--chrome-h', `${el.offsetHeight}px`));
    ro.observe(el);
    return () => {
      ro.disconnect();
      root.style.removeProperty('--chrome-h');
    };
  }, []);

  const isAdmin = me.data?.roles.includes('ADMIN') ?? false;

  const signOut = async () => {
    await identityApi.logout().catch(() => undefined);
    await navigate('/start');
    // The next person to sign in on this device starts empty.
    queryClient.clear();
    clearDrafts();
    clearSavedFilters();
    setBadge(0);
  };

  return (
    <div className="flex min-h-dvh">
      <a
        href="#main"
        className="sr-only z-50 rounded-sm bg-accent px-3 py-2 text-accent-ink focus:not-sr-only focus:fixed focus:top-2 focus:left-2"
      >
        {en.app.skipToContent}
      </a>

      {/* Rail: icons at md, icons + labels at lg. Hidden on phones (bottom bar instead). */}
      {!onboarding && (
        <nav
          aria-label={en.nav.primary}
          className="sticky top-0 hidden h-dvh w-[72px] shrink-0 flex-col border-r border-line bg-surface md:flex lg:w-56"
        >
          <div className="flex h-16 items-center gap-2.5 px-5">
            <Logo />
            <span className="hidden font-display text-lg font-semibold lg:inline">{en.app.name}</span>
          </div>
          <ul className="flex flex-1 flex-col gap-0.5 px-3 py-2">
            {(isAdmin ? [...NAV, ADMIN_ITEM] : NAV).map((item) => (
              <li key={item.to}>
                <NavLink
                  to={item.to}
                  end={item.to === '/'}
                  title={item.label}
                  data-tour={item.tour}
                  className={({ isActive }) =>
                    cn(
                      'flex h-10 items-center gap-3 rounded-sm px-3 text-sm font-medium transition-colors duration-[var(--duration-fast)]',
                      isActive ? 'bg-accent-soft text-ink' : 'text-ink-2 hover:bg-raised hover:text-ink',
                    )
                  }
                >
                  <Icon name={item.icon} size={18} />
                  <span className="sr-only lg:not-sr-only">{item.label}</span>
                </NavLink>
              </li>
            ))}
          </ul>
        </nav>
      )}

      <div className="flex min-w-0 flex-1 flex-col">
        {/* One sticky block so the account menu and Exit demo stay reachable while scrolling.
            The top inset keeps it below the iPhone status bar, where taps only scroll the page. */}
        <div ref={chrome} className="sticky top-0 z-30 bg-canvas pt-[env(safe-area-inset-top)]">
          <header className="relative flex h-14 items-center gap-2 border-b border-line bg-canvas px-4 md:px-6">
            <div className="flex items-center gap-2 md:hidden">
              <Logo size={24} />
              <span className="font-display font-semibold">{en.app.name}</span>
            </div>
            {navigation.state === 'loading' && (
              <span aria-hidden className="absolute inset-x-0 bottom-0 h-0.5 animate-pulse bg-accent" />
            )}
            <div className="ml-auto flex items-center gap-1">
              {!onboarding && (
                <NavLink
                  to="/share"
                  title={en.nav.addJob}
                  data-tour="add-job"
                  className="inline-flex h-10 items-center gap-1.5 rounded-sm px-2.5 text-sm font-medium text-ink-2 hover:bg-raised hover:text-ink aria-[current=page]:text-accent-strong"
                >
                  <Icon name="plus" />
                  <span className="sr-only sm:not-sr-only">{en.nav.addJob}</span>
                </NavLink>
              )}
              {!onboarding && <NotificationBell />}
              <AccountMenu
                name={me.data?.displayName}
                email={me.data?.email}
                admin={isAdmin}
                demo={MOCK}
                onSignOut={() => void signOut()}
              />
            </div>
          </header>
          {MOCK && (
            <div
              role="region"
              aria-label={en.account.demoTitle}
              className="flex items-center justify-between gap-3 border-b border-line bg-raised px-4 py-1 text-sm md:px-6"
            >
              <p className="min-w-0 text-ink-2">
                <span aria-hidden className="font-medium text-ink sm:hidden">
                  {en.account.demoShort}
                </span>
                <span className="sr-only font-medium text-ink sm:not-sr-only">{en.account.demoTitle}</span>{' '}
                <span className="hidden sm:inline">{en.account.demoBody}</span>
              </p>
              <label className="ml-auto flex shrink-0 items-center gap-1.5 text-ink-2">
                <span className="sr-only md:not-sr-only">{en.account.demoAs}</span>
                <select
                  value={demoField()}
                  onChange={(e) => {
                    const field = CAREER_FIELDS.find((f) => f === e.target.value);
                    if (field) window.location.assign(demoAs(field));
                  }}
                  className="min-h-10 rounded-sm bg-transparent px-1 font-medium text-ink"
                >
                  {CAREER_FIELDS.map((f) => (
                    <option key={f} value={f}>
                      {en.account.demoFields[f]}
                    </option>
                  ))}
                </select>
              </label>
              <button
                type="button"
                onClick={() => void signOut()}
                className="-my-1 inline-flex min-h-10 shrink-0 items-center rounded-sm px-2 font-medium text-accent-strong underline-offset-2 hover:underline"
              >
                {en.account.exitDemo}
              </button>
            </div>
          )}
        </div>
        {!online && (
          <p
            role="status"
            className="flex items-center justify-center gap-2 border-b border-warm bg-raised px-4 py-2 text-sm text-ink"
          >
            <Icon name="wifiOff" className="shrink-0 text-warm" />
            {en.app.offline}
          </p>
        )}

        <main
          id="main"
          tabIndex={-1}
          className="flex-1 pb-[calc(4.5rem+env(safe-area-inset-bottom)+var(--vv-lift,0px))] outline-none md:pb-0"
        >
          <ErrorBoundary resetKey={location.pathname}>
            {/* Keyed by section (/matches, /copilot), so moving to another page fades it in quickly
                instead of snapping. Not by the whole path: the copilot adds the chat's id to its own
                address mid-answer, and a fresh mount there would drop the answer. */}
            <div key={section(location.pathname)} className="page-enter">
              <Outlet />
            </div>
          </ErrorBoundary>
        </main>
      </div>

      {!onboarding && (
        <nav
          aria-label={en.nav.primary}
          data-hidden={barHidden}
          className="bar-slide fixed inset-x-0 bottom-[var(--vv-lift,0px)] z-30 border-t border-line bg-surface pb-[env(safe-area-inset-bottom)] md:hidden"
        >
          <ul className="grid grid-cols-5">
            {NAV.filter((n) => n.mobile).map((item) => (
              <li key={item.to}>
                <NavLink
                  to={item.to}
                  end={item.to === '/'}
                  data-tour={item.tour}
                  onClick={(e) => {
                    // Tapping the tab you are already on scrolls back to the top, as native apps do.
                    if (e.currentTarget.getAttribute('aria-current') === 'page') {
                      window.scrollTo({ top: 0, behavior: 'smooth' });
                    }
                  }}
                  className={({ isActive }) =>
                    cn(
                      'press flex h-16 min-w-0 flex-col items-center justify-center gap-1 px-0.5 text-xs font-medium',
                      isActive ? 'text-ink' : 'text-ink-3',
                    )
                  }
                >
                  {({ isActive }) => (
                    <>
                      {/* The active tab's icon sits on a soft pill (Material 3, LinkedIn, Instagram). */}
                      <span className="relative flex h-8 w-14 items-center justify-center">
                        {isActive && (
                          <span
                            aria-hidden
                            className="nav-pill absolute inset-0 rounded-full bg-accent-soft"
                          />
                        )}
                        <Icon
                          name={item.icon}
                          size={20}
                          className={cn('relative', isActive && 'text-accent-strong')}
                          strokeWidth={isActive ? 2.25 : 1.75}
                        />
                      </span>
                      <span
                        className="max-w-full truncate max-[350px]:text-[0.65rem] max-[350px]:tracking-tight"
                        aria-hidden={item.short ? true : undefined}
                      >
                        {item.short ?? item.label}
                      </span>
                      {item.short && <span className="sr-only">{item.label}</span>}
                    </>
                  )}
                </NavLink>
              </li>
            ))}
          </ul>
        </nav>
      )}
      <PageAnnouncer />
      {!onboarding && tourOpen && (
        <Suspense fallback={null}>
          <GuidedTour />
        </Suspense>
      )}
    </div>
  );
}
