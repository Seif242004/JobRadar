import { Link } from 'react-router';
import { Button } from '@/components/ui/Button';
import { Page, Panel } from '@/components/ui/Page';
import { help as helpText } from '@/i18n/help';
import { tour as tourText } from '@/i18n/tour';
import { fmt } from '@/i18n/fmt';
import { startTour } from '@/features/tour/tourStore';
import { GO_TO, ON_JOBS, SINGLE } from './shortcuts';

const t = helpText;

/** Help and documentation (Nielsen #10): the loop, where things are, the score in plain words. */
export function HelpPage() {
  return (
    <Page
      title={t.title}
      lede={t.lede}
      actions={
        <Button variant="primary" icon="radar" onClick={startTour}>
          {tourText.restart}
        </Button>
      }
    >
      <Panel className="p-5">
        <h2 className="mb-4 text-lg font-semibold">{t.flowTitle}</h2>
        <ol className="grid gap-4 sm:grid-cols-2">
          {t.flow.map((step, i) => (
            <li key={step.title} className="flex gap-3">
              <span
                aria-hidden
                className="flex size-7 shrink-0 items-center justify-center rounded-full bg-accent-soft text-sm font-semibold text-accent-strong"
              >
                <span className="glyph-center">{i + 1}</span>
              </span>
              <div>
                <p className="font-medium">{step.title}</p>
                <p className="text-sm text-ink-2">{step.body}</p>
              </div>
            </li>
          ))}
        </ol>
      </Panel>

      <Panel className="p-5">
        <h2 className="mb-3 text-lg font-semibold">{t.pagesTitle}</h2>
        <ul className="flex flex-col divide-y divide-line">
          {t.pages.map((p) => (
            <li key={p.to} className="flex flex-wrap items-baseline gap-x-3 gap-y-1 py-3">
              <Link to={p.to} className="font-medium text-accent-strong hover:underline">
                {p.name}
              </Link>
              <span className="text-sm text-ink-2">{p.body}</span>
            </li>
          ))}
        </ul>
      </Panel>

      <Panel className="p-5">
        <h2 className="mb-3 text-lg font-semibold">{t.extrasTitle}</h2>
        <dl className="grid gap-4 sm:grid-cols-2">
          {t.extras.map((s) => (
            <div key={s.name}>
              <dt className="font-medium">{s.name}</dt>
              <dd className="text-sm text-ink-2">{s.body}</dd>
            </div>
          ))}
        </dl>
      </Panel>

      <Panel className="p-5">
        <h2 className="mb-3 text-lg font-semibold">{t.scoreTitle}</h2>
        <dl className="grid gap-3 sm:grid-cols-3">
          {t.score.map((s) => (
            <div key={s.name}>
              <dt className="font-medium">{s.name}</dt>
              <dd className="text-sm text-ink-2">{s.body}</dd>
            </div>
          ))}
        </dl>
      </Panel>

      <Panel className="hidden p-5 md:block">
        <h2 className="mb-1 text-lg font-semibold">{t.shortcutsTitle}</h2>
        <p className="mb-3 text-sm text-ink-2">{t.shortcutsLede}</p>
        <ul className="grid gap-2 sm:grid-cols-2">
          {[
            ...GO_TO.map((s) => ({ ...s, keys: fmt(t.goTo, { key: s.key }) })),
            ...SINGLE.map((s) => ({ ...s, keys: s.key })),
            ...ON_JOBS.map((s) => ({ ...s, keys: s.key })),
          ].map((s) => (
            <li key={s.label} className="flex items-center justify-between gap-3 text-sm">
              <span>{s.label}</span>
              <kbd className="rounded-xs border border-line-strong px-1.5 py-0.5 font-mono text-xs text-ink-2">
                {s.keys}
              </kbd>
            </li>
          ))}
        </ul>
      </Panel>

      <Panel className="p-5">
        <h2 className="mb-1 text-lg font-semibold">{t.privacyTitle}</h2>
        <p className="text-sm text-ink-2">{t.privacy}</p>
        <p className="mt-2 text-sm text-ink-2">{t.privacyAi}</p>
      </Panel>
    </Page>
  );
}
