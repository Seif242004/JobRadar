import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { applicationsApi, type Application } from '@/api/applications';
import { qk } from '@/api/queryKeys';
import { Button, ButtonLink } from '@/components/ui/Button';
import { Field, Input, Textarea } from '@/components/ui/Field';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { messageOf } from '@/lib/http/errors';
import { formatWhen, localInput } from '@/lib/time';
import { addInterview } from './calendar';

const t = en.posting.progress;

function useSaved(postingId: string) {
  const queryClient = useQueryClient();
  return (app: Application) => {
    queryClient.setQueryData(qk.applications.forPosting(postingId), app);
    void queryClient.invalidateQueries({ queryKey: qk.applications.list() });
  };
}

/** When the interview is, once there is one: the date, a way into the calendar, and a way to clear it. */
export function InterviewTime({ app }: { app: Application }) {
  const toast = useToast();
  const saved = useSaved(app.postingId);
  const save = useMutation({
    mutationFn: (at: string | null) => applicationsApi.saveInterview(app.id, at),
    onSuccess: (updated) => {
      saved(updated);
      toast.show(
        updated.interviewAt
          ? fmt(t.interviewSaved, { when: formatWhen(updated.interviewAt) })
          : t.interviewCleared,
        'success',
      );
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  const [value, setValue] = useState(app.interviewAt ? localInput(app.interviewAt) : '');
  const changed = value !== (app.interviewAt ? localInput(app.interviewAt) : '');
  return (
    <div className="flex flex-col gap-2">
      <Field label={t.interview} hint={t.interviewHint}>
        <Input type="datetime-local" value={value} onChange={(e) => setValue(e.target.value)} />
      </Field>
      <div className="flex flex-wrap gap-2 empty:hidden">
        {changed && value && (
          <Button
            size="sm"
            variant="primary"
            loading={save.isPending}
            onClick={() => save.mutate(new Date(value).toISOString())}
          >
            {t.saveInterview}
          </Button>
        )}
        {!changed && app.interviewAt && (
          <Button
            size="sm"
            icon="clock"
            onClick={() =>
              addInterview({
                id: app.id,
                postingId: app.postingId,
                title: app.postingTitle ?? '',
                company: app.companyName,
                at: app.interviewAt ?? '',
                notes: app.notes ?? null,
              })
            }
          >
            {t.addInterview}
          </Button>
        )}
        <ButtonLink
          size="sm"
          icon="check"
          to={`/postings/${app.postingId}?practise=1`}
          replace
          preventScrollReset
        >
          {t.prepare}
        </ButtonLink>
        {app.interviewAt && (
          <Button
            size="sm"
            variant="ghost"
            disabled={save.isPending}
            onClick={() => {
              setValue('');
              save.mutate(null);
            }}
          >
            {t.clearInterview}
          </Button>
        )}
      </div>
    </div>
  );
}

/** The person's own notes on an application: names, questions, what was agreed. Never sent anywhere. */
export function ApplicationNotes({ app }: { app: Application }) {
  const toast = useToast();
  const saved = useSaved(app.postingId);
  const kept = app.notes ?? '';
  const [draft, setDraft] = useState<string | null>(null);
  const save = useMutation({
    mutationFn: (notes: string) => applicationsApi.saveNotes(app.id, notes),
    onSuccess: (updated) => {
      saved(updated);
      setDraft(null);
      toast.show(t.notesSaved, 'success', { durationMs: 2500 });
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  const dirty = draft !== null && draft.trim() !== kept;
  return (
    <div className="flex flex-col gap-2">
      <Field label={t.notes} hint={t.notesHint}>
        <Textarea
          dir="auto"
          rows={3}
          maxLength={4000}
          placeholder={t.notesPlaceholder}
          value={draft ?? kept}
          onChange={(e) => setDraft(e.target.value)}
        />
      </Field>
      {dirty && (
        <div className="flex gap-2">
          <Button size="sm" variant="primary" loading={save.isPending} onClick={() => save.mutate(draft)}>
            {t.saveNotes}
          </Button>
          <Button size="sm" variant="ghost" onClick={() => setDraft(null)}>
            {en.app.cancel}
          </Button>
        </div>
      )}
    </div>
  );
}
