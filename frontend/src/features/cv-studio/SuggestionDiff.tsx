import { flagValues, type Suggestion } from '@/api/profile';
import { diffWords, markTerms } from '@/lib/diff';
import { cv } from '@/i18n/cv';
import { cn } from '@/lib/cn';

/**
 * A rewrite shown as one word-level diff: removed words struck through, added words highlighted,
 * and any added word that a flag names (a new skill or number) underlined in the warning colour so
 * the user sees exactly what would be claimed that the original did not say.
 */
export function SuggestionDiff({ suggestion }: { suggestion: Suggestion }) {
  const flagged = [...flagValues(suggestion, 'NEW_SKILL'), ...flagValues(suggestion, 'NEW_NUMBER')];
  const before = suggestion.originalText ?? '';
  // A suggestion with no original adds a new bullet: everything shows as added.
  const all = diffWords(before, suggestion.proposedText);
  // One or two changes read well inside the line. More than that and the old and new words run into each
  // other, so the new line stands alone with its new words marked, and the old one under it.
  const apart = all.filter((s) => s.op === 'del' && s.text.trim()).length > 2;
  const segments = apart ? all.filter((s) => s.op !== 'del') : all;
  return (
    <div className="flex flex-col gap-1.5" data-testid="suggestion-diff">
      <p className="leading-7 text-ink">
        {segments.map((seg, i) => {
          if (seg.op === 'same') return <span key={i}>{seg.text}</span>;
          if (seg.op === 'del') {
            return (
              <del key={i} className="mr-1 rounded-xs bg-danger-soft text-ink-3 decoration-danger">
                {seg.text}
              </del>
            );
          }
          return (
            <ins key={i} className="rounded-xs bg-accent-soft no-underline">
              {markTerms(seg.text, flagged).map((part, j) =>
                part.flagged ? (
                  <mark
                    key={j}
                    data-flagged="true"
                    className={cn(
                      'bg-transparent text-ink underline decoration-warm decoration-2 underline-offset-4',
                    )}
                  >
                    {part.text}
                  </mark>
                ) : (
                  <span key={j}>{part.text}</span>
                ),
              )}
            </ins>
          );
        })}
      </p>
      {apart && (
        <p className="text-sm text-ink-3">
          {cv.was} <del className="no-underline">{before}</del>
        </p>
      )}
    </div>
  );
}
