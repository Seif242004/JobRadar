import { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router';
import { identityApi } from '@/api/identity';
import { Logo } from '@/components/domain/Logo';
import { Button, ButtonLink } from '@/components/ui/Button';
import { Icon, type IconName } from '@/components/ui/Icon';
import { DEMO_ACCOUNT, MOCK_MODE } from '@/features/auth/demo';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { messageOf } from '@/lib/http/errors';
import { session } from '@/lib/http/session';

const t = en.landing;
const REPO = 'https://github.com/Seif242004/JobRadar';

/** Where each blip sits on the hero scope, in viewBox units (0..200), and where its label goes. */
const BLIP_AT = [
  { x: 122, y: 74, label: 'right-[2%] top-[18%]' },
  { x: 78, y: 112, label: 'left-[0%] top-[54%]' },
  { x: 132, y: 136, label: 'right-[0%] bottom-[10%]' },
] as const;

/**
 * Signs a visitor into the demo (mock mode) and opens `to`. With a real backend it sends them to
 * sign in first, coming back to `to` afterwards.
 */
function useEnter() {
  const navigate = useNavigate();
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const enter = async (to: string) => {
    if (session.isSignedIn) {
      void navigate(to);
      return;
    }
    if (!MOCK_MODE) {
      void navigate(to === '/' ? '/sign-in' : `/sign-in?next=${encodeURIComponent(to)}`);
      return;
    }
    setBusy(to);
    setError(null);
    try {
      await identityApi.login(DEMO_ACCOUNT.email, DEMO_ACCOUNT.password);
      void navigate(to);
    } catch (err) {
      setError(messageOf(err));
    } finally {
      setBusy(null);
    }
  };
  return { enter, busy, error };
}

function HeroScope() {
  return (
    <div className="relative mx-auto aspect-square w-full max-w-[26rem]">
      <svg viewBox="0 0 200 200" role="img" aria-label={t.scopeLabel} className="size-full">
        <defs>
          <radialGradient id="landing-glow" cx="50%" cy="50%" r="50%">
            <stop offset="0%" stopColor="var(--accent)" stopOpacity="0.18" />
            <stop offset="100%" stopColor="var(--accent)" stopOpacity="0" />
          </radialGradient>
          <linearGradient id="landing-sweep" x1="0" y1="0" x2="1" y2="0">
            <stop offset="0%" stopColor="#3fb27f" stopOpacity="0" />
            <stop offset="100%" stopColor="#3fb27f" stopOpacity="0.45" />
          </linearGradient>
        </defs>
        <circle cx="100" cy="100" r="98" fill="var(--scope-bg)" />
        <circle cx="100" cy="100" r="98" fill="url(#landing-glow)" />
        {[30, 55, 80].map((r) => (
          <circle key={r} cx="100" cy="100" r={r} fill="none" stroke="var(--scope-ring)" strokeWidth="1" />
        ))}
        <path d="M100 4V196M4 100H196" stroke="var(--scope-ring)" strokeWidth="0.75" />
        <g className="scope-sweep">
          <path d="M100 100 L100 4 A96 96 0 0 1 183 52 Z" fill="url(#landing-sweep)" />
          <path d="M100 100 L183 52" stroke="#3fb27f" strokeWidth="1.5" strokeLinecap="round" />
        </g>
        {BLIP_AT.map((b, i) => (
          <g key={b.x}>
            <circle
              cx={b.x}
              cy={b.y}
              r="9"
              fill="#f2555a"
              className="scope-ping"
              style={{ animationDelay: `${i * 0.7}s` }}
            />
            <circle cx={b.x} cy={b.y} r="4.5" fill={i < 2 ? '#f2555a' : '#e0a33e'} />
          </g>
        ))}
        <circle cx="100" cy="100" r="3" fill="#3fb27f" />
      </svg>
      {/* Labels are decoration for sighted users; the svg's label already says what they show. */}
      {t.blips.map((b, i) => (
        <div
          key={b.title}
          aria-hidden
          className={`landing-float absolute ${BLIP_AT[i]?.label ?? ''} hidden max-w-[13rem] rounded-md border border-line-strong bg-surface/95 px-3 py-2 shadow-[var(--shadow-overlay)] sm:block`}
          style={{ animationDelay: `${i * 0.4}s` }}
        >
          <p className="truncate text-sm font-medium text-ink">{b.title}</p>
          <p className="flex items-center justify-between gap-3 text-xs text-ink-3">
            <span>{b.place}</span>
            <span className="font-semibold text-hot">{b.score}</span>
          </p>
        </div>
      ))}
    </div>
  );
}

/**
 * Public front door (Nielsen #2 and #6): says in one line what JobRadar does, shows it, and gives
 * one obvious way in to each part. Signed-in visitors get "Open my radar" instead of sign-up.
 */
export function LandingPage() {
  const { enter, busy, error } = useEnter();
  const signedIn = session.isSignedIn;

  useEffect(() => {
    document.title = `${t.title} · ${en.app.titleSuffix}`;
  }, []);

  const primary = signedIn ? (
    <ButtonLink to="/" variant="primary" icon="radar">
      {t.openRadar}
    </ButtonLink>
  ) : MOCK_MODE ? (
    <Button variant="primary" icon="radar" loading={busy === '/'} onClick={() => void enter('/')}>
      {t.tryDemo}
    </Button>
  ) : (
    <ButtonLink to="/join" variant="primary">
      {t.createAccount}
    </ButtonLink>
  );

  return (
    <div className="min-h-dvh bg-canvas text-ink">
      <header className="sticky top-0 z-30 border-b border-line bg-canvas pt-[env(safe-area-inset-top)]">
        <div className="mx-auto flex h-16 max-w-6xl items-center justify-between gap-4 px-4 md:px-8">
          <Link to="/start" aria-label={t.nav} className="flex items-center gap-2.5">
            <Logo size={30} />
            <span className="font-display text-lg font-semibold">{en.app.name}</span>
          </Link>
          {!signedIn && (
            <Link
              to="/sign-in"
              className="rounded-sm px-3 py-2 text-sm font-medium text-ink-2 hover:bg-raised hover:text-ink"
            >
              {t.signIn}
            </Link>
          )}
        </div>
      </header>

      <main>
        <section className="mx-auto grid max-w-6xl items-center gap-10 px-4 pt-6 pb-16 md:grid-cols-[1.1fr_1fr] md:px-8 md:pt-12 md:pb-24">
          <div className="landing-rise flex flex-col gap-6">
            <p className="w-fit rounded-full border border-line bg-surface px-3 py-1 text-xs font-medium text-accent-strong">
              {t.eyebrow}
            </p>
            <h1 className="font-display text-4xl leading-[1.05] font-semibold tracking-tight text-balance md:text-[3.5rem]">
              {t.heroTitle}
            </h1>
            <p className="max-w-xl text-lg text-ink-2">{t.heroLede}</p>
            <div className="flex flex-wrap items-center gap-3">
              {primary}
              <a
                href="#how"
                className="inline-flex h-10 items-center rounded-sm px-3 text-sm font-medium text-ink-2 hover:bg-raised hover:text-ink"
              >
                {t.seeHow}
              </a>
            </div>
            {MOCK_MODE && !signedIn && <p className="text-sm text-ink-3">{t.demoNote}</p>}
            {error && (
              <p role="alert" className="text-sm text-danger">
                {error}
              </p>
            )}
          </div>
          <HeroScope />
        </section>

        <section aria-label={t.title} className="border-y border-line bg-surface">
          <dl className="mx-auto grid max-w-6xl gap-6 px-4 py-8 sm:grid-cols-3 md:px-8">
            {t.facts.map((f) => (
              <div key={f.value} className="flex flex-col gap-1">
                <dt className="font-display text-lg font-semibold">{f.value}</dt>
                <dd className="text-sm text-ink-2">{f.label}</dd>
              </div>
            ))}
          </dl>
        </section>

        <section id="how" className="mx-auto max-w-6xl scroll-mt-6 px-4 py-16 md:px-8">
          <h2 className="font-display text-2xl font-semibold md:text-3xl">{t.howTitle}</h2>
          <p className="mt-1 text-ink-2">{t.howLede}</p>
          <ol className="mt-8 grid gap-6 md:grid-cols-3">
            {t.how.map((s, i) => (
              <li key={s.title} className="flex gap-4">
                <span
                  aria-hidden
                  className="flex size-9 shrink-0 items-center justify-center rounded-full bg-accent-soft font-display font-semibold text-accent-strong"
                >
                  {i + 1}
                </span>
                <div>
                  <h3 className="font-semibold">{s.title}</h3>
                  <p className="text-sm text-ink-2">{s.body}</p>
                </div>
              </li>
            ))}
          </ol>
        </section>

        <section className="mx-auto max-w-6xl px-4 pb-16 md:px-8">
          <h2 className="font-display text-2xl font-semibold md:text-3xl">{t.insideTitle}</h2>
          <p className="mt-1 text-ink-2">{t.insideLede}</p>
          <ul className="mt-8 grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
            {t.sections.map((s) => (
              <li key={s.to}>
                <button
                  type="button"
                  onClick={() => void enter(s.to)}
                  disabled={busy !== null}
                  aria-label={fmt(t.open, { name: s.name })}
                  className="group flex h-full w-full flex-col gap-3 rounded-lg border border-line bg-surface p-5 text-left transition-colors duration-[var(--duration-fast)] hover:border-line-strong hover:bg-raised disabled:opacity-60"
                >
                  <span className="flex size-10 items-center justify-center rounded-md bg-accent-soft text-accent-strong">
                    <Icon name={s.icon as IconName} size={20} />
                  </span>
                  <span className="font-semibold">{s.name}</span>
                  <span className="text-sm text-ink-2">{s.body}</span>
                  <span className="mt-auto inline-flex items-center gap-1 text-sm font-medium text-accent-strong">
                    {fmt(t.open, { name: s.name })}
                    <Icon
                      name="chevronRight"
                      size={14}
                      className="transition-transform duration-[var(--duration-fast)] group-hover:translate-x-0.5"
                    />
                  </span>
                </button>
              </li>
            ))}
          </ul>
        </section>

        <section className="mx-auto max-w-6xl px-4 pb-20 md:px-8">
          <div className="flex flex-col items-start gap-4 rounded-lg border border-line-strong bg-surface p-6 md:flex-row md:items-center md:justify-between md:p-8">
            <div>
              <h2 className="font-display text-xl font-semibold md:text-2xl">{t.ctaTitle}</h2>
              <p className="text-ink-2">{t.ctaLede}</p>
            </div>
            {primary}
          </div>
        </section>
      </main>

      <footer className="border-t border-line">
        <div className="mx-auto flex max-w-6xl flex-wrap items-center justify-between gap-3 px-4 py-6 text-sm text-ink-3 md:px-8">
          <p>{t.footer}</p>
          <a href={REPO} target="_blank" rel="noreferrer" className="hover:text-ink hover:underline">
            {t.source}
          </a>
        </div>
      </footer>
    </div>
  );
}
