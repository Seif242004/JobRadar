import { Link } from 'react-router';
import { z } from 'zod';
import type { Part } from './chatModel';
import { FitScore } from '@/components/domain/FitScore';
import { Icon } from '@/components/ui/Icon';
import { Spinner } from '@/components/ui/Spinner';
import { copilot as copilotText } from '@/i18n/copilot';
import { cv as cvText } from '@/i18n/cv';
import { fmt } from '@/i18n/fmt';
import { formatAge } from '@/lib/time';

const t = copilotText;

const postingItems = z.object({
  items: z.array(
    z.object({
      postingId: z.string(),
      title: z.string(),
      companyName: z.string().nullish(),
      fitScore: z.number().nullish(),
      ageMinutes: z.number().nullish(),
      similarity: z.number().nullish(),
    }),
  ),
});
const proposed = z.object({
  applicationId: z.string(),
  postingTitle: z.string().nullish(),
  status: z.string().nullish(),
});
const tailored = z.object({ id: z.string(), postingId: z.string(), atsScore: z.number().nullish() });
const drafts = z.object({ count: z.number() });
const explained = z.object({
  postingId: z.string(),
  fitScore: z.number().nullish(),
  reason: z.string().nullish(),
});

/** Compact rendering of one tool call: what the copilot did, and the result as something clickable. */
export function ToolCard({ part }: { part: Extract<Part, { type: 'tool' }> }) {
  const { call, result } = part;
  const name = t.toolNames[call.name] ?? call.name;
  if (!result) {
    return (
      <div className="flex items-center gap-2 text-sm text-ink-3" role="status">
        <Spinner size={14} />
        {t.toolActive[call.name] ?? t.toolRunning}
      </div>
    );
  }
  const body = renderResult(call.name, result.result);
  return (
    <div
      className="flex flex-col gap-2 rounded-md border border-line bg-raised p-3 text-sm"
      data-testid={`tool-${call.name}`}
    >
      <p className="flex items-center gap-2 font-medium text-ink-2">
        <Icon
          name={result.ok ? 'check' : 'x'}
          size={14}
          className={result.ok ? 'text-success' : 'text-danger'}
        />
        {name}
        {result.summary && <span className="font-normal text-ink-3">{result.summary}</span>}
      </p>
      {body ?? (
        <details>
          <summary className="cursor-pointer text-ink-3">{t.showDetails}</summary>
          <pre className="mt-2 max-h-48 overflow-auto text-xs text-ink-2">
            {JSON.stringify(result.result, null, 2)}
          </pre>
        </details>
      )}
    </div>
  );
}

function renderResult(name: string, raw: unknown) {
  if (name === 'search_postings' || name === 'list_matches') {
    const r = postingItems.safeParse(raw);
    if (!r.success) return null;
    return (
      <ul className="grid gap-2 sm:grid-cols-2">
        {r.data.items.slice(0, 6).map((p) => (
          <li key={p.postingId}>
            <Link
              to={`/postings/${p.postingId}`}
              className="flex items-center gap-3 rounded-sm border border-line bg-surface p-2.5 hover:border-line-strong"
            >
              <FitScore fit={p.fitScore ?? (p.similarity != null ? p.similarity * 100 : null)} />
              <span className="min-w-0">
                <span className="block truncate font-medium text-ink">{p.title}</span>
                <span className="block truncate text-ink-3">
                  {p.companyName}
                  {p.ageMinutes != null && <span className="ml-2">{formatAge(p.ageMinutes)}</span>}
                </span>
              </span>
            </Link>
          </li>
        ))}
      </ul>
    );
  }
  if (name === 'propose_application') {
    const r = proposed.safeParse(raw);
    if (!r.success) return null;
    return (
      <p className="flex flex-wrap items-center gap-x-3 gap-y-1">
        <span className="text-ink">{fmt(t.proposedCard, { title: r.data.postingTitle ?? '' })}</span>
        <Link
          to="/applications?tab=queue"
          className="font-medium text-accent-strong underline underline-offset-2"
        >
          {t.reviewIt}
        </Link>
      </p>
    );
  }
  if (name === 'tailor_cv') {
    const r = tailored.safeParse(raw);
    if (!r.success) return null;
    return (
      <p className="flex flex-wrap items-center gap-x-3">
        <span className="text-ink">{fmt(t.tailoredCard, { n: Math.round(r.data.atsScore ?? 0) })}</span>
        <Link
          to={`/postings/${r.data.postingId}`}
          className="font-medium text-accent-strong underline underline-offset-2"
        >
          {cvText.openPosting}
        </Link>
      </p>
    );
  }
  if (name === 'draft_bullets') {
    const r = drafts.safeParse(raw);
    if (!r.success) return null;
    return (
      <p className="flex flex-wrap items-center gap-x-3">
        <span className="text-ink">{fmt(t.draftsCard, { n: r.data.count })}</span>
        <Link to="/cv?tab=bullets" className="font-medium text-accent-strong underline underline-offset-2">
          {t.confirmDrafts}
        </Link>
      </p>
    );
  }
  if (name === 'suggest_bullet_improvements') {
    const r = drafts.safeParse(raw);
    if (!r.success) return null;
    return (
      <p className="flex flex-wrap items-center gap-x-3">
        <span className="text-ink">{fmt(t.suggestionsCard, { n: r.data.count })}</span>
        <Link
          to="/cv?tab=suggestions"
          className="font-medium text-accent-strong underline underline-offset-2"
        >
          {t.reviewSuggestions}
        </Link>
      </p>
    );
  }
  if (name === 'explain_match') {
    const r = explained.safeParse(raw);
    if (!r.success) return null;
    return (
      <Link to={`/postings/${r.data.postingId}`} className="flex items-center gap-3 hover:underline">
        <FitScore fit={r.data.fitScore} />
        <span className="text-ink-2">{r.data.reason}</span>
      </Link>
    );
  }
  return null;
}
