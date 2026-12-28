import type { QueryClient } from '@tanstack/react-query';
import type { ComponentType } from 'react';
import {
  createBrowserRouter,
  createMemoryRouter,
  Outlet,
  redirect,
  ScrollRestoration,
  type LoaderFunctionArgs,
  type RouteObject,
} from 'react-router';
import { fromOpening, startOpening } from '@/api/opening';
import { profileApi, profileSchema, type Profile } from '@/api/profile';
import { qk } from '@/api/queryKeys';
import { refreshSession } from '@/lib/http/client';
import { session } from '@/lib/http/session';
import { AppShell } from './AppShell';
import { BootScreen } from './BootScreen';
import { NotFound, RouteError } from './RouteError';

const BASENAME = import.meta.env.BASE_URL.replace(/\/$/, '');

/**
 * The route path of a loader's request, without the deploy prefix (/JobRadar on GitHub Pages).
 * Loaders see the full URL, but redirect() and ?next= take paths inside the app.
 */
export function appPath(url: URL): string {
  const path =
    BASENAME && url.pathname.startsWith(BASENAME) ? url.pathname.slice(BASENAME.length) : url.pathname;
  return path.startsWith('/') ? path : `/${path}`;
}

/**
 * Restores the session from the refresh token after a reload; otherwise sends to the landing page or
 * sign-in. When the server does not answer, the error page offers a retry and the session is kept.
 */
async function requireSession({ request }: LoaderFunctionArgs, lastSeen: boolean) {
  if (!session.isSignedIn && session.refreshToken) {
    const restored = refreshSession();
    // With last visit's lists at hand the screen opens now: every request waits for this refresh, and
    // a rejected one goes to sign-in through the session handler (App.tsx).
    if (lastSeen) {
      restored.catch(() => undefined);
      return null;
    }
    await restored;
  }
  if (!session.isSignedIn) {
    const url = new URL(request.url);
    const next = appPath(url) + url.search;
    throw redirect(next === '/' ? '/start' : `/sign-in?next=${encodeURIComponent(next)}`);
  }
  return null;
}

function protectedLoader(queryClient: QueryClient) {
  return async (args: LoaderFunctionArgs) => {
    const known = queryClient.getQueryData<Profile>(qk.profile);
    const path = appPath(new URL(args.request.url));
    // Coming back to the radar: the new access token and what the radar shows arrive in one answer.
    const comingBack = path === '/' && !session.isSignedIn && session.refreshToken !== null;
    if (comingBack) startOpening(queryClient, known, { comingBack });
    await requireSession(args, Boolean(known?.preferences.onboardingCompletedAt));
    const profile = await queryClient.query({
      queryKey: qk.profile,
      queryFn: () => fromOpening('profile', profileSchema, () => profileApi.get()),
      staleTime: 'static',
    });
    const onboarding = path.startsWith('/welcome');
    const copilot = path.startsWith('/copilot');
    // First run goes through the wizard; the copilot stays reachable for "build my CV in chat".
    if (!profile.preferences.onboardingCompletedAt && !onboarding && !copilot) throw redirect('/welcome');
    if (path === '/' && !comingBack) startOpening(queryClient, profile);
    return null;
  };
}

/** The landing page is public, but knows whether the visitor is already signed in. */
async function restoreSession() {
  if (!session.isSignedIn && session.refreshToken) await refreshSession().catch(() => undefined);
  return null;
}

async function guestOnly() {
  // A server that does not answer yet still shows the sign-in page; the saved session stays for later.
  if (!session.isSignedIn && session.refreshToken) await refreshSession().catch(() => false);
  if (session.isSignedIn) throw redirect('/');
  return null;
}

const page = <T extends Record<string, unknown>>(load: () => Promise<T>, name: keyof T) => ({
  lazy: async () => ({ Component: (await load())[name] as ComponentType }),
});

/**
 * Fetches the code of the screens in the bar once the first one is up and the phone is idle, so moving
 * between them waits for nothing. Skipped when the person asked their browser to save data.
 */
export function preloadScreens() {
  const saveData = (navigator as { connection?: { saveData?: boolean } }).connection?.saveData;
  if (saveData) return;
  const load = () => {
    void import('@/features/matches/MatchesPage')
      .then(() => import('@/features/posting/PostingPage'))
      .then(() => import('@/features/applications/ApplicationsPage'))
      .then(() => import('@/features/cv-studio/CvStudioPage'))
      .catch(() => undefined);
  };
  // Safari has no requestIdleCallback.
  if ('requestIdleCallback' in window) window.requestIdleCallback(load, { timeout: 5_000 });
  else setTimeout(load, 2_000);
}

export function routes(queryClient: QueryClient): RouteObject[] {
  return [
    {
      // A page opens at its top, and Back returns to where the list was left.
      element: (
        <>
          {/* The first page of a visit has no key of its own, and took the place of whatever was open before. */}
          <ScrollRestoration getKey={(at) => (at.key === 'default' ? at.pathname + at.search : at.key)} />
          <Outlet />
        </>
      ),
      errorElement: <RouteError />,
      HydrateFallback: BootScreen,
      children: [
        {
          path: '/start',
          loader: restoreSession,
          ...page(() => import('@/features/landing/LandingPage'), 'LandingPage'),
        },
        {
          path: '/sign-in',
          loader: guestOnly,
          ...page(() => import('@/features/auth/AuthPage'), 'SignInPage'),
        },
        {
          path: '/join',
          loader: guestOnly,
          ...page(() => import('@/features/auth/AuthPage'), 'CreateAccountPage'),
        },
        {
          path: '/',
          loader: protectedLoader(queryClient),
          // Re-run the onboarding check only on real navigations, not on every search-param change.
          shouldRevalidate: ({ currentUrl, nextUrl }) => currentUrl.pathname !== nextUrl.pathname,
          element: <AppShell />,
          errorElement: <RouteError />,
          children: [
            { index: true, ...page(() => import('@/features/radar/RadarPage'), 'RadarPage') },
            {
              path: 'welcome',
              ...page(() => import('@/features/onboarding/OnboardingPage'), 'OnboardingPage'),
            },
            { path: 'matches', ...page(() => import('@/features/matches/MatchesPage'), 'MatchesPage') },
            {
              path: 'postings/:postingId',
              ...page(() => import('@/features/posting/PostingPage'), 'PostingPage'),
            },
            { path: 'cv', ...page(() => import('@/features/cv-studio/CvStudioPage'), 'CvStudioPage') },
            {
              path: 'applications',
              ...page(() => import('@/features/applications/ApplicationsPage'), 'ApplicationsPage'),
            },
            // One route with an optional id, so starting a new chat does not remount (and abort) the stream.
            {
              path: 'copilot/:conversationId?',
              ...page(() => import('@/features/copilot/CopilotPage'), 'CopilotPage'),
            },
            {
              path: 'notifications',
              ...page(() => import('@/features/notifications/NotificationsPage'), 'NotificationsPage'),
            },
            { path: 'share', ...page(() => import('@/features/share/SharePage'), 'SharePage') },
            { path: 'help', ...page(() => import('@/features/help/HelpPage'), 'HelpPage') },
            { path: 'settings', ...page(() => import('@/features/settings/SettingsPage'), 'SettingsPage') },
            // One route for every tab, so switching tabs keeps the page.
            { path: 'admin/:section?', ...page(() => import('@/features/admin/AdminPage'), 'AdminPage') },
            { path: '*', element: <NotFound /> },
          ],
        },
      ],
    },
  ];
}

export function createAppRouter(queryClient: QueryClient) {
  // Under GitHub Pages the app lives below /<repo>/, so routes are matched past that prefix.
  return createBrowserRouter(routes(queryClient), { basename: BASENAME || '/' });
}

export function createTestRouter(queryClient: QueryClient, initialEntries: string[]) {
  return createMemoryRouter(routes(queryClient), { initialEntries });
}
