import { useEffect, useMemo, useState } from 'react';
import { Button } from '@/components/ui/Button';
import { Dialog } from '@/components/ui/Dialog';
import { Icon } from '@/components/ui/Icon';
import { useToast } from '@/components/ui/toastContext';
import type { Resume } from '@/features/resume/model';
import { parseResumeText, type ResumeLine } from '@/features/resume/parse';
import { pdfLines } from '@/features/resume/pdfText';
import { fmt } from '@/i18n/fmt';
import { systemReads as t } from '@/i18n/systemReads';
import { partsFound, type Part } from './found';

/** The finished PDF read again, on this device: its text in order, and the parts that were found in it. */
export function SystemReadsDialog({
  resume,
  bytes,
  onClose,
}: {
  resume: Resume;
  bytes: ArrayBuffer;
  onClose: () => void;
}) {
  const toast = useToast();
  const [read, setRead] = useState<ResumeLine[] | 'failed'>();
  useEffect(() => {
    let on = true;
    pdfLines(new File([bytes.slice(0)], 'cv.pdf'), true).then(
      (lines) => on && setRead(lines),
      () => on && setRead('failed'),
    );
    return () => {
      on = false;
    };
  }, [bytes]);
  const lines = Array.isArray(read) ? read : null;
  const text = lines?.map((l) => l.text.replace(/\t/g, '    ')).join('\n') ?? '';
  const parts = useMemo(() => (lines ? partsFound(resume, parseResumeText(lines)) : []), [lines, resume]);
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(text);
      toast.show(t.copied, 'success');
    } catch {
      toast.show(t.copyFailed, 'error');
    }
  };
  return (
    <Dialog
      open
      wide
      onClose={onClose}
      title={t.title}
      footer={
        lines && (
          <Button icon="copy" onClick={() => void copy()}>
            {t.copy}
          </Button>
        )
      }
    >
      <div className="flex flex-col gap-5">
        <p className="text-sm text-ink-2">{t.lede}</p>
        {read === undefined && <p role="status">{t.loading}</p>}
        {read === 'failed' && <p role="alert">{t.failed}</p>}
        {lines && (
          <>
            <section className="flex flex-col gap-2" aria-labelledby="sr-found">
              <h3 id="sr-found" className="font-sans text-base font-semibold tracking-normal text-ink">
                {t.found}
              </h3>
              <ul className="grid gap-x-6 sm:grid-cols-2">
                {parts.map((p) => (
                  <PartRow key={p.id} part={p} />
                ))}
              </ul>
            </section>
            <section className="flex flex-col gap-2" aria-labelledby="sr-text">
              <h3 id="sr-text" className="font-sans text-base font-semibold tracking-normal text-ink">
                {t.text}
              </h3>
              <p
                // Lets the arrow keys scroll the dialog, which has nothing else to land on.
                tabIndex={0}
                role="group"
                aria-labelledby="sr-text"
                dir="auto"
                className="rounded-sm border border-line bg-raised p-3 font-mono text-xs leading-relaxed whitespace-pre-wrap text-ink"
              >
                {text}
              </p>
            </section>
          </>
        )}
      </div>
    </Dialog>
  );
}

function PartRow({ part: p }: { part: Part }) {
  const good = p.found === p.has;
  const said =
    p.has === 0
      ? t.none
      : p.has > 1
        ? fmt(t.count, { n: p.found, of: p.has })
        : p.value && good
          ? p.value
          : good
            ? t.yes
            : t.no;
  return (
    <li className="flex items-baseline gap-2 border-b border-line py-2 text-sm">
      <span aria-hidden className={p.has === 0 ? 'text-ink-3' : good ? 'text-success' : 'text-accent-strong'}>
        <Icon name={p.has > 0 && good ? 'check' : 'x'} size={14} />
      </span>
      <span className="text-ink-2">{t.parts[p.id]}</span>
      <span dir="auto" className="ms-auto min-w-0 truncate text-end text-ink">
        {said}
      </span>
    </li>
  );
}
