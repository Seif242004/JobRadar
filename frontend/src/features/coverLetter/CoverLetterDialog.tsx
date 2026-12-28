import { useMemo, useState } from 'react';
import { Link } from 'react-router';
import type { Posting } from '@/api/ingestion';
import { Button } from '@/components/ui/Button';
import { Dialog } from '@/components/ui/Dialog';
import { Field, Input, Select, Textarea } from '@/components/ui/Field';
import { useToast } from '@/components/ui/toastContext';
import { cvBaseName } from '@/features/resume/fileName';
import { useCvLibrary, versionName } from '@/features/resume/library';
import { rankVersions, type JobForTailoring } from '@/features/resume/tailor';
import { coverLetter as t } from '@/i18n/coverLetter';
import { fmt } from '@/i18n/fmt';
import { resume as resumeText } from '@/i18n/resume';
import { deliverFile } from '@/lib/files/deliver';
import { letterFor, wordCount } from './letter';
import { letterPdf } from './letterPdf';
import { WORD_TYPE, wordOf } from '@/features/resume/word/writeWord';

/** A cover letter for one job from one of the person's one-page CVs, to edit, copy or download. */
export function CoverLetterDialog({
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
      text: [posting.title, posting.description].filter(Boolean).join('\n'),
    }),
    [posting],
  );
  const pages = useMemo(() => rankVersions(versions, job), [versions, job]);
  const [chosen, setChosen] = useState<string | null>(null);
  const base = (pages.find((r) => r.version.id === chosen) ?? pages[0])?.version;
  const [why, setWhy] = useState('');
  const made = useMemo(() => (base ? letterFor(base.resume, job, why) : ''), [base, job, why]);
  // Edits belong to the CV they were made on; another CV starts a fresh letter.
  const [edit, setEdit] = useState<{ base: string; text: string } | null>(null);
  const edited = edit !== null && edit.base === base?.id;
  const text = edited ? edit.text : made;
  const [making, setMaking] = useState(false);

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(text);
      toast.show(t.copied, 'success');
    } catch {
      toast.show(t.copyFailed, 'error');
    }
  };
  const nameOf = (type: string) =>
    `${cvBaseName(base?.resume.name ?? '', 'cover letter', posting.companyName)}.${type}`;
  const word = async () => {
    if (!base) return;
    const how = await deliverFile(new Blob([wordOf(base.resume, text)], { type: WORD_TYPE }), nameOf('docx'));
    if (how === 'needs-tap') toast.show(t.again);
  };
  const download = async () => {
    if (!base) return;
    setMaking(true);
    try {
      const bytes = await letterPdf(base.resume, text);
      const how = await deliverFile(new Blob([bytes.slice()], { type: 'application/pdf' }), nameOf('pdf'));
      if (how === 'needs-tap') toast.show(t.again);
    } catch {
      toast.show(t.failed, 'error');
    } finally {
      setMaking(false);
    }
  };

  return (
    <Dialog
      open={open}
      onClose={onClose}
      title={t.title}
      wide
      footer={
        base && (
          <>
            <Button variant="ghost" icon="copy" onClick={() => void copy()}>
              {t.copy}
            </Button>
            <Button variant="ghost" icon="file" aria-label={t.wordLong} onClick={() => void word()}>
              {t.word}
            </Button>
            <Button variant="primary" icon="download" loading={making} onClick={() => void download()}>
              {t.download}
            </Button>
          </>
        )
      }
    >
      <div className="flex flex-col gap-5">
        <p className="font-medium text-ink">
          {[posting.title, posting.companyName].filter(Boolean).join(' · ')}
        </p>
        {!base ? (
          <div className="flex flex-col gap-3">
            <p className="text-ink-2">{t.noCv}</p>
            <Link to="/cv" className="w-fit font-medium text-accent-strong hover:underline" onClick={onClose}>
              {t.openStudio}
            </Link>
          </div>
        ) : (
          <>
            <p className="-mt-3 text-sm text-ink-2">{t.lede}</p>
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
            {!edited && (
              <Field label={t.why} hint={t.whyHint}>
                <Input dir="auto" maxLength={300} value={why} onChange={(e) => setWhy(e.target.value)} />
              </Field>
            )}
            <Field label={t.body} hint={fmt(t.words, { n: wordCount(text) })}>
              <Textarea
                dir="auto"
                rows={14}
                value={text}
                onChange={(e) => setEdit({ base: base.id, text: e.target.value })}
              />
            </Field>
            {edited && (
              <Button variant="ghost" className="w-fit" onClick={() => setEdit(null)}>
                {t.rewrite}
              </Button>
            )}
          </>
        )}
      </div>
    </Dialog>
  );
}
