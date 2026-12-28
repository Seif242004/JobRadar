import { useState } from 'react';
import { Link } from 'react-router';
import { Dialog } from '@/components/ui/Dialog';
import { Icon } from '@/components/ui/Icon';
import { useToast } from '@/components/ui/toastContext';
import type { Resume } from '@/features/resume/model';
import { fmt } from '@/i18n/fmt';
import { formFill as t } from '@/i18n/formFill';
import { formParts, type FormPart } from './formParts';

/** The CV as the boxes of an application form: a tap copies one, so nothing is typed twice. */
export function FormFillDialog({
  resume,
  cvName,
  onClose,
}: {
  resume: Resume | null;
  /** Which CV this is, where the person did not just pick it. */
  cvName?: string;
  onClose: () => void;
}) {
  const toast = useToast();
  /** Ticked once copied, so the person sees where they are in a long form. */
  const [done, setDone] = useState<ReadonlySet<string>>(new Set());
  const copy = async (key: string, part: FormPart) => {
    try {
      await navigator.clipboard.writeText(part.value);
      setDone((d) => new Set(d).add(key));
      toast.show(fmt(t.copied, { what: part.label }), 'success', { durationMs: 1800 });
    } catch {
      toast.show(t.copyFailed, 'error');
    }
  };
  return (
    <Dialog open onClose={onClose} title={t.title} wide>
      {!resume ? (
        <div className="flex flex-col gap-3">
          <p className="text-ink-2">{t.noCv}</p>
          <Link to="/cv" onClick={onClose} className="w-fit font-medium text-accent-strong hover:underline">
            {t.openStudio}
          </Link>
        </div>
      ) : (
        <div className="flex flex-col gap-4">
          <p className="text-sm text-ink-2">{cvName ? fmt(t.lede, { cv: cvName }) : t.ledeThis}</p>
          {formParts(resume).map((g) => (
            <section key={g.id} className="flex flex-col gap-1.5">
              {g.title && <h3 className="font-sans text-base font-semibold tracking-normal">{g.title}</h3>}
              <ul className="divide-y divide-line rounded-sm border border-line">
                {g.parts.map((part, i) => {
                  const key = `${g.id}:${i}`;
                  return (
                    <li key={key}>
                      <button
                        type="button"
                        onClick={() => void copy(key, part)}
                        className="flex w-full items-start gap-3 px-3 py-2.5 text-left hover:bg-raised"
                      >
                        <span className="min-w-0 flex-1">
                          <span className="block text-xs text-ink-3">
                            <span className="sr-only">{t.copy} </span>
                            {part.label}
                          </span>
                          <span
                            dir="auto"
                            className="line-clamp-3 text-sm break-words whitespace-pre-line text-ink"
                          >
                            {part.value}
                          </span>
                        </span>
                        <Icon
                          name={done.has(key) ? 'check' : 'copy'}
                          size={16}
                          className={
                            done.has(key) ? 'mt-1 shrink-0 text-success' : 'mt-1 shrink-0 text-ink-3'
                          }
                        />
                      </button>
                    </li>
                  );
                })}
              </ul>
            </section>
          ))}
        </div>
      )}
    </Dialog>
  );
}
