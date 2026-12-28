import { useState } from 'react';
import { Button, MailButtonLink } from '@/components/ui/Button';
import { Dialog } from '@/components/ui/Dialog';
import { Field, Input, Textarea } from '@/components/ui/Field';
import { useToast } from '@/components/ui/toastContext';
import { mailtoOf, type EmailDraft } from '@/features/coldEmail/draft';
import { useProfile } from '@/features/matches/useProfile';
import { en } from '@/i18n/en';
import { followUpMessage, type FollowUpAbout } from './followUpMessage';

const t = en.applications.followUpMessage;

/** The follow-up, written and ready to send from the person's own mail. JobRadar sends nothing here. */
export function FollowUpDialog({
  about,
  to = '',
  onClose,
}: {
  /** The application to follow up on; null keeps the dialog closed. */
  about: FollowUpAbout | null;
  to?: string | undefined;
  onClose: () => void;
}) {
  const toast = useToast();
  const name = useProfile().data?.header.fullName ?? '';
  const [edit, setEdit] = useState<EmailDraft | null>(null);
  const draft = about && (edit ?? followUpMessage(about, name));
  const kind = about?.kind ? t.kinds[about.kind] : null;
  const close = () => {
    setEdit(null);
    onClose();
  };
  const copy = async () => {
    if (!draft) return;
    try {
      await navigator.clipboard.writeText(draft.body);
      toast.show(t.copied, 'success');
    } catch {
      toast.show(t.copyFailed, 'error');
    }
  };
  return (
    <Dialog
      open={about !== null}
      onClose={close}
      title={kind ? kind.title : t.title}
      footer={
        draft && (
          <>
            <Button icon="copy" onClick={() => void copy()}>
              {t.copy}
            </Button>
            <MailButtonLink variant="primary" icon="mail" href={mailtoOf(to, draft)}>
              {t.open}
            </MailButtonLink>
          </>
        )
      }
    >
      {draft && (
        <div className="flex flex-col gap-4">
          <p className="text-sm">{kind ? kind.lede : t.lede}</p>
          <Field label={t.subject}>
            <Input value={draft.subject} onChange={(e) => setEdit({ ...draft, subject: e.target.value })} />
          </Field>
          <Field label={t.body}>
            <Textarea
              rows={11}
              value={draft.body}
              onChange={(e) => setEdit({ ...draft, body: e.target.value })}
            />
          </Field>
        </div>
      )}
    </Dialog>
  );
}
