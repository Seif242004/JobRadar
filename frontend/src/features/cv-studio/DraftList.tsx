import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { SECTIONS, profileApi, type DraftBullet } from '@/api/profile';
import { qk } from '@/api/queryKeys';
import { Button } from '@/components/ui/Button';
import { Select, Textarea } from '@/components/ui/Field';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { messageOf } from '@/lib/http/errors';

const t = en.onboarding;

/** Draft bullets (from a PDF, the copilot or a v1 import) waiting for the user to confirm or edit. */
export function DraftList({ emptyText }: { emptyText?: string }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const drafts = useQuery({ queryKey: qk.drafts, queryFn: ({ signal }) => profileApi.drafts(signal) });
  const [edits, setEdits] = useState<Record<string, { text: string; section: DraftBullet['section'] }>>({});
  const [confirmed, setConfirmed] = useState(0);

  const valueOf = (d: DraftBullet) => edits[d.id] ?? { text: d.text, section: d.section };
  const removeFromCache = (id: string) => {
    queryClient.setQueryData<{ items: DraftBullet[] }>(qk.drafts, (old) =>
      old ? { items: old.items.filter((d) => d.id !== id) } : old,
    );
  };

  const confirm = useMutation({
    mutationFn: (d: DraftBullet) => profileApi.confirmDraft(d.id, { ...valueOf(d), group: d.group ?? null }),
    onSuccess: (_bullet, d) => {
      removeFromCache(d.id);
      setConfirmed((n) => n + 1);
      void queryClient.invalidateQueries({ queryKey: qk.profile, exact: true });
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  const discard = useMutation({
    mutationFn: (id: string) => profileApi.discardDraft(id),
    onMutate: removeFromCache,
    onError: (e) => {
      toast.show(messageOf(e), 'error');
      void queryClient.invalidateQueries({ queryKey: qk.drafts });
    },
  });

  const items = drafts.data?.items ?? [];
  if (drafts.isPending) return null;
  if (items.length === 0) {
    return (
      <div className="flex flex-col gap-1">
        {confirmed > 0 && <p className="text-sm text-success">{fmt(t.confirmedCount, { n: confirmed })}</p>}
        {emptyText && <p className="text-ink-2">{emptyText}</p>}
      </div>
    );
  }

  return (
    <section aria-labelledby="drafts-title" className="flex flex-col gap-3">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h2 id="drafts-title" className="text-xl font-semibold">
            {t.draftsTitle}
          </h2>
          <p className="text-ink-2">{t.draftsLede}</p>
        </div>
        <Button
          size="sm"
          variant="primary"
          icon="check"
          onClick={() => {
            items.forEach((d) => {
              confirm.mutate(d);
            });
          }}
        >
          {fmt(t.confirmAll, { n: items.length })}
        </Button>
      </div>
      <ul className="flex flex-col divide-y divide-line rounded-lg border border-line bg-surface">
        {items.map((d) => {
          const v = valueOf(d);
          return (
            <li key={d.id} className="flex flex-col gap-2 p-4">
              <div className="flex flex-wrap items-center gap-2 text-sm text-ink-3">
                <Select
                  aria-label={en.cv.section}
                  className="h-8 w-auto text-sm"
                  value={v.section}
                  onChange={(e) => {
                    setEdits((x) => ({
                      ...x,
                      [d.id]: { ...v, section: e.target.value as DraftBullet['section'] },
                    }));
                  }}
                >
                  {SECTIONS.map((s) => (
                    <option key={s} value={s}>
                      {en.cv.sections[s]}
                    </option>
                  ))}
                </Select>
                {d.group && <span>{d.group}</span>}
              </div>
              <Textarea
                aria-label={en.cv.text}
                value={v.text}
                rows={2}
                onChange={(e) => {
                  setEdits((x) => ({ ...x, [d.id]: { ...v, text: e.target.value } }));
                }}
              />
              <div className="flex gap-2">
                <Button
                  size="sm"
                  variant="primary"
                  icon="check"
                  onClick={() => confirm.mutate(d)}
                  disabled={!v.text.trim()}
                >
                  {t.confirm}
                </Button>
                <Button size="sm" variant="ghost" onClick={() => discard.mutate(d.id)}>
                  {t.discard}
                </Button>
              </div>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
