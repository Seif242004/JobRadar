import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { applicationsApi, type Application } from '@/api/applications';
import { qk } from '@/api/queryKeys';
import { Button } from '@/components/ui/Button';
import { Field, Input } from '@/components/ui/Field';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { messageOf } from '@/lib/http/errors';
import { formatDate } from '@/lib/time';

const t = en.posting.progress;
const DAY = 86_400_000;
const day = (at: number) => new Date(at).toISOString().slice(0, 10);

/**
 * For an application written down days after it was sent: the real day, so the follow-up reminder comes
 * when it should and the statistics are right. Folded away, because most are marked the day they happen.
 */
export function AppliedOn({ app }: { app: Application }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const kept = (app.sentAt ?? app.createdAt).slice(0, 10);
  const [value, setValue] = useState(kept);
  const [today] = useState(() => Date.now());
  const save = useMutation({
    mutationFn: () => applicationsApi.appliedOn(app.id, value),
    onSuccess: (updated) => {
      queryClient.setQueryData(qk.applications.forPosting(app.postingId), updated);
      toast.show(fmt(t.appliedOnSaved, { date: formatDate(updated.sentAt ?? value) }), 'success');
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
    onSettled: () => void queryClient.invalidateQueries({ queryKey: qk.applications.all }),
  });
  return (
    <details className="group text-sm">
      <summary className="cursor-pointer text-ink-2 hover:text-ink">{t.appliedOn}</summary>
      <div className="flex flex-wrap items-end gap-2 pt-2">
        <Field label={t.appliedDay} className="min-w-40 flex-1">
          <Input
            type="date"
            value={value}
            min={day(today - 365 * DAY)}
            max={day(today)}
            onChange={(e) => setValue(e.target.value)}
          />
        </Field>
        <Button disabled={!value || value === kept} loading={save.isPending} onClick={() => save.mutate()}>
          {t.saveAppliedOn}
        </Button>
      </div>
    </details>
  );
}
