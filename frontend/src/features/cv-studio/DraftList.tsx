import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { SECTIONS, profileApi, type Bullet, type Section } from '@/api/profile';
import { qk } from '@/api/queryKeys';
import { Button } from '@/components/ui/Button';
import { Select, Textarea } from '@/components/ui/Field';
import { useToast } from '@/components/ui/toastContext';
import { onboarding as onboardingText } from '@/i18n/onboarding';
import { cv as cvText } from '@/i18n/cv';
import { fmt } from '@/i18n/fmt';
import { messageOf } from '@/lib/http/errors';
import { putBack, useUndoable } from '@/lib/useUndoable';

const t = onboardingText;

/**
 * Draft bullets (status DRAFT, from a PDF, the copilot or a v1 import) waiting for the user to confirm
 * or edit. An edited draft is saved first (PUT), then confirmed; nothing is used until it is ACTIVE.
 */
export function DraftList({ emptyText }: { emptyText?: string }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const drafts = useQuery({ queryKey: qk.drafts, queryFn: ({ signal }) => profileApi.drafts(signal) });
  const [edits, setEdits] = useState<Record<string, { text: string; section: Section }>>({});
  const [confirmed, setConfirmed] = useState(0);

  const valueOf = (d: Bullet) => edits[d.id] ?? { text: d.text, section: d.section };
  const removeFromCache = (ids: string[]) => {
    queryClient.setQueryData<Bullet[]>(qk.drafts, (old) => old?.filter((d) => !ids.includes(d.id)));
  };

  const confirm = useMutation({
    mutationFn: async (list: Bullet[]) => {
      for (const d of list) {
        const v = valueOf(d);
        if (v.text !== d.text || v.section !== d.section) {
          await profileApi.updateBullet(d.id, {
            section: v.section,
            group: d.group ?? null,
            text: v.text.trim(),
            priority: d.priority,
          });
        }
      }
      return profileApi.confirmDrafts(list.map((d) => d.id));
    },
    onSuccess: (bullets, list) => {
      removeFromCache(list.map((d) => d.id));
      setConfirmed((n) => n + bullets.length);
      void queryClient.invalidateQueries({ queryKey: qk.profile, exact: true });
    },
    onError: (e) => {
      toast.show(messageOf(e), 'error');
      void queryClient.invalidateQueries({ queryKey: qk.drafts });
    },
  });
  const undoable = useUndoable();
  const discardNow = useMutation({
    mutationFn: (id: string) => profileApi.discardDrafts([id]),
    onError: (e) => {
      toast.show(messageOf(e), 'error');
      void queryClient.invalidateQueries({ queryKey: qk.drafts });
    },
  });

  const items = drafts.data ?? [];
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
          loading={confirm.isPending}
          disabled={items.some((d) => !valueOf(d).text.trim())}
          onClick={() => confirm.mutate(items)}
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
                  aria-label={cvText.section}
                  className="h-8 w-auto text-sm"
                  value={v.section}
                  onChange={(e) => {
                    setEdits((x) => ({
                      ...x,
                      [d.id]: { ...v, section: e.target.value as Section },
                    }));
                  }}
                >
                  {SECTIONS.map((s) => (
                    <option key={s} value={s}>
                      {cvText.sections[s]}
                    </option>
                  ))}
                </Select>
                {d.group && <span>{d.group}</span>}
              </div>
              <Textarea
                aria-label={cvText.text}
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
                  onClick={() => confirm.mutate([d])}
                  disabled={!v.text.trim() || confirm.isPending}
                >
                  {t.confirm}
                </Button>
                <Button
                  size="sm"
                  variant="ghost"
                  onClick={() => {
                    const at = items.indexOf(d);
                    undoable({
                      message: t.discarded,
                      apply: () => removeFromCache([d.id]),
                      revert: () =>
                        queryClient.setQueryData<Bullet[]>(qk.drafts, (old) => putBack(old, d, at)),
                      commit: () => discardNow.mutate(d.id),
                    });
                  }}
                >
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
