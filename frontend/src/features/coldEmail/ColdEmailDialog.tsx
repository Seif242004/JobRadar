import { useMutation, useQuery } from '@tanstack/react-query';
import { useMemo, useState } from 'react';
import { Link } from 'react-router';
import { ingestionApi, type Posting } from '@/api/ingestion';
import { tailoringApi } from '@/api/tailoring';
import { Button, MailButtonLink } from '@/components/ui/Button';
import { Dialog } from '@/components/ui/Dialog';
import { Disclosure } from '@/components/ui/Disclosure';
import { Field, Input, Select, Textarea } from '@/components/ui/Field';
import { useToast } from '@/components/ui/toastContext';
import { ai as aiText } from '@/i18n/ai';
import { resume as resumeText } from '@/i18n/resume';
import { coldEmail as coldEmailText } from '@/i18n/coldEmail';
import { fmt } from '@/i18n/fmt';
import { messageOf } from '@/lib/http/errors';
import { whyNoAnswer, worthAnotherTry } from '@/lib/noAnswer';
import { useCvLibrary, versionName } from '@/features/resume/library';
import { rankVersions, type JobForTailoring } from '@/features/resume/tailor';
import { coldEmailRequestOf, guessCompanySite, mailtoOf, templateDraft, type EmailDraft } from './draft';

const t = coldEmailText;

/** The same choice as tailoring: the person lets the AI read the CV being used, remembered here. */
const AI_KEY = 'jobradar.tailor.ai';
const aiChosen = () => {
  try {
    return localStorage.getItem(AI_KEY) === 'on';
  } catch {
    return false;
  }
};
const rememberAi = (on: boolean) => {
  try {
    localStorage.setItem(AI_KEY, on ? 'on' : 'off');
  } catch {
    // A browser that will not store it simply asks again next time.
  }
};

/**
 * Drafts a cold email about one job. The person checks the company's own site first, picks which
 * of their one-page CVs to write from (never the Main CV), and gets a short draft to edit. It never
 * sends: Copy and "Open in mail app" hand the draft to them.
 */
export function ColdEmailDialog({
  posting,
  open,
  onClose,
}: {
  posting: Posting;
  open: boolean;
  onClose: () => void;
}) {
  const toast = useToast();
  const versions = useCvLibrary();
  const job = useMemo<JobForTailoring>(
    () => ({
      title: posting.title,
      company: posting.companyName ?? '',
      text: [posting.title, posting.level, posting.jobType, posting.description].filter(Boolean).join('\n'),
    }),
    [posting],
  );
  const pages = useMemo(() => rankVersions(versions, job), [versions, job]);
  const [chosen, setChosen] = useState<string | null>(null);
  const base = (pages.find((r) => r.version.id === chosen) ?? pages[0])?.version;

  const [site, setSite] = useState(() => guessCompanySite(posting) ?? '');
  const check = useMutation({ mutationFn: (url: string) => ingestionApi.companySite(url) });
  const note = check.data?.description ?? null;

  const [ai, setAi] = useState(aiChosen);
  const chooseAi = (on: boolean) => {
    rememberAi(on);
    setAi(on);
  };
  const requestBody = useMemo(
    () => (base?.resume ? coldEmailRequestOf(base.resume, job, note) : null),
    [base, job, note],
  );
  const written = useQuery({
    queryKey: ['cold-email', posting.id, base?.id ?? '', JSON.stringify(requestBody)],
    queryFn: ({ signal }) =>
      requestBody ? tailoringApi.coldEmail(requestBody, signal) : Promise.reject(new Error('no CV')),
    enabled: open && ai && requestBody !== null,
    retry: false,
    staleTime: Infinity,
  });

  const template = useMemo(() => (base?.resume ? templateDraft(base.resume, job) : null), [base, job]);
  const generated: EmailDraft | null = ai && written.data ? written.data : template;
  // Edits belong to the draft they were made on; a new CV or a new AI draft starts fresh.
  const draftKey = `${base?.id ?? ''}|${ai && written.data ? 'ai' : 'template'}|${generated?.body ?? ''}`;
  const [edit, setEdit] = useState<(EmailDraft & { key: string }) | null>(null);
  const draft = edit?.key === draftKey ? edit : generated;
  const change = (patch: Partial<EmailDraft>) => {
    if (draft) setEdit({ ...draft, ...patch, key: draftKey });
  };

  const addresses = [...new Set([...posting.contactEmails, ...(check.data?.contactEmails ?? [])])];
  const [to, setTo] = useState(posting.contactEmails[0] ?? '');
  const cvName = base ? versionName(base, versions.indexOf(base), resumeText.library.first) : '';

  const copy = async () => {
    if (!draft) return;
    try {
      await navigator.clipboard.writeText(`${draft.subject}\n\n${draft.body}`);
      toast.show(t.copied, 'success');
    } catch {
      toast.show(t.copyFailed, 'error');
    }
  };

  const aiLine = !ai
    ? null
    : written.isFetching
      ? t.ai.working
      : written.isError
        ? `${aiText.noAnswer[whyNoAnswer(written.error)]} ${t.ai.instead}`
        : written.data
          ? fmt(t.ai.done, { model: written.data.model ?? 'AI' })
          : t.ai.working;

  return (
    <Dialog
      open={open}
      onClose={onClose}
      title={t.title}
      footer={
        draft && (
          <>
            <Button variant="ghost" icon="file" onClick={() => void copy()}>
              {t.copy}
            </Button>
            <MailButtonLink variant="primary" icon="mail" href={mailtoOf(to, draft)}>
              {t.open}
            </MailButtonLink>
          </>
        )
      }
    >
      <div className="flex flex-col gap-5">
        <p className="font-medium text-ink">
          {[posting.title, posting.companyName].filter(Boolean).join(' · ')}
        </p>

        {!base?.resume || !draft ? (
          <div className="flex flex-col gap-3">
            <p className="text-ink-2">{t.noCv}</p>
            <Link to="/cv" className="w-fit font-medium text-accent-strong hover:underline" onClick={onClose}>
              {t.openStudio}
            </Link>
          </div>
        ) : (
          <>
            {pages.length > 1 && (
              <Field label={t.basedOn} className="sm:max-w-xs">
                <Select value={base.id} onChange={(e) => setChosen(e.target.value)}>
                  {pages.map((r) => (
                    <option key={r.version.id} value={r.version.id}>
                      {versionName(r.version, versions.indexOf(r.version), resumeText.library.first)}
                    </option>
                  ))}
                </Select>
              </Field>
            )}

            <Field label={t.to} hint={t.toHint}>
              <Input type="email" value={to} onChange={(e) => setTo(e.target.value)} autoComplete="off" />
            </Field>
            {addresses.length > 0 && (
              <div className="-mt-3 flex flex-wrap gap-2">
                {addresses
                  .filter((a) => a !== to)
                  .map((a) => (
                    <Button key={a} size="sm" variant="ghost" icon="mail" onClick={() => setTo(a)}>
                      {fmt(t.useAddress, { address: a })}
                    </Button>
                  ))}
              </div>
            )}
            <Field label={t.subject}>
              <Input value={draft.subject} onChange={(e) => change({ subject: e.target.value })} />
            </Field>
            <Field label={t.body}>
              <Textarea rows={13} value={draft.body} onChange={(e) => change({ body: e.target.value })} />
            </Field>
            <div className="flex flex-col gap-1 text-sm text-ink-3">
              <p>{fmt(t.attach, { cv: cvName })}</p>
              <p>{t.neverSends}</p>
            </div>
            {edit?.key === draftKey && (
              <Button variant="ghost" className="w-fit" onClick={() => setEdit(null)}>
                {t.rewrite}
              </Button>
            )}

            {/* The email can be read and sent as it is; what can make it better comes after it. */}
            {ai ? (
              <div className="flex items-center justify-between gap-3 text-sm">
                <p className="text-ink-2" role="status">
                  {aiLine}
                </p>
                {written.isError && !written.isFetching && worthAnotherTry(whyNoAnswer(written.error)) ? (
                  <Button size="sm" className="shrink-0" onClick={() => void written.refetch()}>
                    {aiText.tryAgain}
                  </Button>
                ) : (
                  <Button size="sm" variant="ghost" className="shrink-0" onClick={() => chooseAi(false)}>
                    {t.ai.turnOff}
                  </Button>
                )}
              </div>
            ) : (
              <div className="flex items-center justify-between gap-3 rounded-md bg-raised py-2.5 pr-2.5 pl-3">
                <p className="text-sm text-ink-2">{t.ai.offHint}</p>
                <Button size="sm" variant="secondary" className="shrink-0" onClick={() => chooseAi(true)}>
                  {t.ai.turnOn}
                </Button>
              </div>
            )}

            <Disclosure
              className="rounded-md border border-line px-3"
              summaryClass="text-sm font-medium text-ink"
              summary={check.data ? fmt(t.siteRead, { company: posting.companyName ?? site }) : t.siteOpen}
            >
              <form
                className="flex flex-col gap-3 pb-3.5"
                onSubmit={(e) => {
                  e.preventDefault();
                  if (site.trim()) check.mutate(site.trim());
                }}
              >
                <div className="flex items-end gap-2">
                  <Field label={t.site} className="min-w-0 flex-1">
                    <Input
                      type="url"
                      inputMode="url"
                      placeholder="https://"
                      value={site}
                      onChange={(e) => setSite(e.target.value)}
                    />
                  </Field>
                  <Button type="submit" className="shrink-0" disabled={!site.trim() || check.isPending}>
                    {check.isPending ? t.checking : t.check}
                  </Button>
                </div>
                <p className="-mt-1.5 text-sm text-ink-3">{t.siteHint}</p>
                {check.isError && (
                  <p className="text-sm text-danger" role="alert">
                    {fmt(t.siteFailed, { reason: messageOf(check.error) })}
                  </p>
                )}
                {check.data && (
                  <div className="flex flex-col gap-2 rounded-sm bg-raised px-3 py-2.5 text-sm" role="status">
                    {check.data.description ? (
                      <>
                        <p className="font-medium text-ink-2">
                          {fmt(t.siteSays, { company: check.data.name ?? posting.companyName ?? site })}
                        </p>
                        <p className="text-ink">{check.data.description}</p>
                      </>
                    ) : (
                      <p className="text-ink-2">{t.siteNothing}</p>
                    )}
                  </div>
                )}
              </form>
            </Disclosure>
          </>
        )}
      </div>
    </Dialog>
  );
}
