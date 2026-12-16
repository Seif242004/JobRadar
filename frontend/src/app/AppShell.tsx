import { useQuery } from '@tanstack/react-query';
import { NavLink, Outlet, useLocation, useNavigate, useNavigation } from 'react-router';
import { identityApi } from '@/api/identity';
import { qk } from '@/api/queryKeys';
import { Logo } from '@/components/domain/Logo';
import { IconButton } from '@/components/ui/Button';
import { Icon, type IconName } from '@/components/ui/Icon';
import { useShortcuts } from '@/features/help/shortcuts';
import { NotificationBell } from '@/features/notifications/NotificationBell';
import { useLiveNotifications } from '@/features/notifications/useLiveNotifications';
import { en } from '@/i18n/en';
import { cn } from '@/lib/cn';
import { setThemeChoice } from '@/lib/theme';
import { useOnline } from '@/lib/useOnline';
import { GuidedTour } from '@/features/tour/GuidedTour';
import { useFirstRunTour } from '@/features/tour/tourStore';
import { ErrorBoundary } from './ErrorBoundary';

interface NavItem {
  to: string;
  label: string;
  icon: IconName;
  mobile: boolean;
  /** Anchor for the guided tour. */
  tour?: string;
}

const NAV: NavItem[] = [
  { to: '/', tour: 'radar', label: en.nav.radar, icon: 'radar', mobile: true },
  { to: '/matches', tour: 'matches', label: en.nav.matches, icon: 'list', mobile: true },
  { to: '/applications', tour: 'applications', label: en.nav.applications, icon: 'briefcase', mobile: true },
  { to: '/cv', tour: 'cv', label: en.nav.cv, icon: 'file', mobile: true },
  { to: '/copilot', tour: 'copilot', label: en.nav.copilot, icon: 'chat', mobile: true },
  { to: '/settings', label: en.nav.settings, icon: 'gear', mobile: false },
];

const MOCK = import.meta.env.VITE_API_MOCK === 'true';

export function AppShell() {
  const location = useLocation();
  const navigation = useNavigation();
  const navigate = useNavigate();
  const me = useQuery({ queryKey: qk.me, queryFn: ({ signal }) => identityApi.me(signal) });
  useLiveNotifications();
  const onboarding = location.pathname.startsWith('/welcome');
  const online = useOnline();
  useShortcuts(!onboarding);
  useFirstRunTour(!onboarding);

  const signOut = async () => {
    await identityApi.logout().catch(() => undefined);
    void navigate('/start');
  };
  const toggleTheme = () => {
    setThemeChoice(document.documentElement.dataset.theme === 'light' ? 'dark' : 'light');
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
            {NAV.map((item) => (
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
          <div className="border-t border-line px-3 py-3">
            <p className="hidden truncate px-3 pb-2 text-sm text-ink-3 lg:block">{me.data?.email}</p>
            <button
              type="button"
              onClick={() => void signOut()}
              title={en.nav.signOut}
              className="flex h-10 w-full items-center gap-3 rounded-sm px-3 text-sm text-ink-2 hover:bg-raised hover:text-ink"
            >
              <Icon name="logout" />
              <span className="sr-only lg:not-sr-only">{en.nav.signOut}</span>
            </button>
          </div>
        </nav>
      )}

      <div className="flex min-w-0 flex-1 flex-col">
        <header className="sticky top-0 z-30 flex h-14 items-center gap-2 border-b border-line bg-canvas/95 px-4 md:px-6">
          <div className="flex items-center gap-2 md:hidden">
            <Logo size={24} />
            <span className="font-display font-semibold">{en.app.name}</span>
          </div>
          {navigation.state === 'loading' && (
            <span aria-hidden className="absolute inset-x-0 bottom-0 h-0.5 animate-pulse bg-accent" />
          )}
          {MOCK && <p className="hidden truncate text-sm text-ink-3 sm:block">{en.app.mockBanner}</p>}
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
            {!onboarding && (
              <NavLink
                to="/help"
                data-tour="help"
                aria-label={en.nav.help}
                title={en.nav.help}
                className="inline-flex size-10 items-center justify-center rounded-sm text-ink-2 hover:bg-raised hover:text-ink aria-[current=page]:text-accent-strong"
              >
                <Icon name="help" />
              </NavLink>
            )}
            <IconButton
              icon="sun"
              label={en.nav.themeToLight}
              className="hidden [[data-theme=dark]_&]:inline-flex"
              onClick={toggleTheme}
            />
            <IconButton
              icon="moon"
              label={en.nav.themeToDark}
              className="hidden [[data-theme=light]_&]:inline-flex"
              onClick={toggleTheme}
            />
            {!onboarding && (
              <NavLink
                to="/settings"
                aria-label={en.nav.settings}
                title={en.nav.settings}
                className="inline-flex size-10 items-center justify-center rounded-sm text-ink-2 hover:bg-raised hover:text-ink md:hidden"
              >
                <Icon name="gear" />
              </NavLink>
            )}
          </div>
        </header>
        {MOCK && (
          <p className="border-b border-line bg-raised px-4 py-1.5 text-center text-xs text-ink-2 sm:hidden">
            {en.app.mockBannerShort}
          </p>
        )}
        {!online && (
          <p
            role="status"
            className="flex items-center justify-center gap-2 border-b border-warm bg-raised px-4 py-2 text-sm text-ink"
          >
            <Icon name="wifiOff" className="shrink-0 text-warm" />
            {en.app.offline}
          </p>
        )}

        <main id="main" tabIndex={-1} className="flex-1 pb-20 outline-none md:pb-0">
          <ErrorBoundary resetKey={location.pathname}>
            <Outlet />
          </ErrorBoundary>
        </main>
      </div>

      {!onboarding && (
        <nav
          aria-label={en.nav.primary}
          className="fixed inset-x-0 bottom-0 z-30 border-t border-line bg-surface md:hidden"
        >
          <ul className="grid grid-cols-5">
            {NAV.filter((n) => n.mobile).map((item) => (
              <li key={item.to}>
                <NavLink
                  to={item.to}
                  end={item.to === '/'}
                  data-tour={item.tour}
                  className={({ isActive }) =>
                    cn(
                      'flex h-16 flex-col items-center justify-center gap-1 text-xs font-medium',
                      isActive ? 'text-accent-strong' : 'text-ink-3',
                    )
                  }
                >
                  <Icon name={item.icon} size={20} />
                  {item.label}
                </NavLink>
              </li>
            ))}
          </ul>
        </nav>
      )}
      {!onboarding && <GuidedTour />}
    </div>
  );
}
