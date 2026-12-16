import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { profileApi, type Profile, type Suggestion } from '@/api/profile';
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
import { messageOf } from '@/lib/http/errors';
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
  const items = suggestions.data.items;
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
    queryClient.setQueryData<{ items: Suggestion[] }>(qk.suggestions, (old) =>
      old ? { items: old.items.filter((x) => x.id !== suggestion.id) } : old,
    );
  };
  const accept = useMutation({
    mutationFn: () => profileApi.acceptSuggestion(suggestion.id, acknowledged),
    onSuccess: (bullet) => {
      drop();
      queryClient.setQueryData<Profile>(qk.profile, (p) =>
        p ? { ...p, bullets: p.bullets.map((b) => (b.id === bullet.id ? bullet : b)) } : p,
      );
      toast.show(t.accepted, 'success');
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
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
      aria-label={suggestion.before}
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
            {suggestion.flags.map((f) => (
              <li key={`${f.kind}-${f.value}`}>
                {fmt(f.kind === 'NEW_SKILL' ? t.flagNewSkill : t.flagNewNumber, { value: f.value })}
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
