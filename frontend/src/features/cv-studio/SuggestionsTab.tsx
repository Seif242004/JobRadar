import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { FLAG_KINDS, flagValues, profileApi, type Profile, type Suggestion } from '@/api/profile';
import { qk } from '@/api/queryKeys';
import { Button } from '@/components/ui/Button';
import { EmptyState } from '@/components/ui/EmptyState';
import { ErrorState } from '@/components/ui/ErrorState';
import { Checkbox } from '@/components/ui/Field';
import { Icon } from '@/components/ui/Icon';
import { SkeletonList } from '@/components/ui/Skeleton';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { ApiError, messageOf } from '@/lib/http/errors';
import { SuggestionDiff } from './SuggestionDiff';

const t = en.cv;

export function SuggestionsTab() {
  const suggestions = useQuery({
    queryKey: qk.suggestions,
    queryFn: ({ signal }) => profileApi.suggestions(signal),
  });
  if (suggestions.isPending) return <SkeletonList rows={3} />;
  if (suggestions.isError)
    return <ErrorState error={suggestions.error} onRetry={() => void suggestions.refetch()} />;
  const items = suggestions.data;
  return (
    <div className="flex flex-col gap-4">
      <p className="text-ink-2">{t.suggestionsLede}</p>
      {items.length === 0 ? (
        <EmptyState icon="pen" body={t.noSuggestions} />
      ) : (
        <ul className="flex flex-col gap-4">
          {items.map((s) => (
            <li key={s.id}>
              <SuggestionCard suggestion={s} />
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

export function SuggestionCard({ suggestion }: { suggestion: Suggestion }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [acknowledged, setAcknowledged] = useState(false);
  const flagged = suggestion.flags.length > 0;

  const drop = () => {
    queryClient.setQueryData<Suggestion[]>(qk.suggestions, (old) =>
      old?.filter((x) => x.id !== suggestion.id),
    );
  };
  const accept = useMutation({
    mutationFn: () => profileApi.acceptSuggestion(suggestion.id, acknowledged),
    onSuccess: ({ bullet }) => {
      drop();
      queryClient.setQueryData<Profile>(qk.profile, (p) => {
        if (!p) return p;
        const known = p.bullets.some((b) => b.id === bullet.id);
        return {
          ...p,
          bullets: known ? p.bullets.map((b) => (b.id === bullet.id ? bullet : b)) : [...p.bullets, bullet],
        };
      });
      toast.show(suggestion.bulletId ? t.accepted : t.acceptedNew, 'success');
    },
    onError: (e) => {
      toast.show(messageOf(e), 'error');
      // Stale or already decided: the list on the server is the truth.
      if (e instanceof ApiError && e.status === 409 && e.code !== 'flags-not-acknowledged')
        void queryClient.invalidateQueries({ queryKey: qk.suggestions });
    },
  });
  const reject = useMutation({
    mutationFn: () => profileApi.rejectSuggestion(suggestion.id),
    onMutate: drop,
    onError: (e) => {
      toast.show(messageOf(e), 'error');
      void queryClient.invalidateQueries({ queryKey: qk.suggestions });
    },
  });

  return (
    <article
      className="flex flex-col gap-3 rounded-lg border border-line bg-surface p-5"
      aria-label={suggestion.originalText ?? suggestion.proposedText}
    >
      <SuggestionDiff suggestion={suggestion} />
      {suggestion.rationale && <p className="text-sm text-ink-3">{suggestion.rationale}</p>}
      {flagged && (
        <div className="flex flex-col gap-2 rounded-md border border-warm/50 p-3">
          <p className="flex items-start gap-2 text-sm text-ink">
            <Icon name="flag" size={16} className="mt-0.5 shrink-0 text-warm" />
            {t.flagWarning}
          </p>
          <ul className="flex flex-wrap gap-x-4 gap-y-1 pl-6 text-sm text-warm">
            {FLAG_KINDS.filter((k) => suggestion.flags.includes(k)).map((kind) => (
              <li key={kind}>
                {fmt(t.flagLabels[kind], { value: flagValues(suggestion, kind).join(', ') || '…' })}
              </li>
            ))}
          </ul>
          <Checkbox
            className="pl-6"
            label={t.acknowledge}
            checked={acknowledged}
            onChange={(e) => {
              setAcknowledged(e.target.checked);
            }}
          />
        </div>
      )}
      <div className="flex gap-2">
        <Button
          size="sm"
          variant="primary"
          icon="check"
          disabled={flagged && !acknowledged}
          loading={accept.isPending}
          onClick={() => accept.mutate()}
        >
          {t.accept}
        </Button>
        <Button size="sm" variant="ghost" icon="x" onClick={() => reject.mutate()}>
          {t.reject}
        </Button>
      </div>
    </article>
  );
}
