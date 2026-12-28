import { useMutation } from '@tanstack/react-query';
import { useState } from 'react';
import { tailoringApi, type CvLineRequest } from '@/api/tailoring';
import { Button } from '@/components/ui/Button';
import { ai as aiText } from '@/i18n/ai';
import { fmt } from '@/i18n/fmt';
import { review as text } from '@/i18n/review';
import { cn } from '@/lib/cn';
import { whyNoAnswer } from '@/lib/noAnswer';
import type { Resume } from '../model';
import { lineOf } from './aiLine';
import { apply, review, type Finding } from './review';

const t = text.coach.ai;

/**
 * AI wordings of one weak line, asked for by pressing a button that says what is sent. Each is rated like
 * the rest of the CV, and one that would lower the score is not shown.
 */
export function AiWordings({
  resume,
  finding: f,
  onAccept,
}: {
  resume: Resume;
  finding: Finding;
  onAccept: (value: string) => void;
}) {
  const line = lineOf(resume, f);
  const [pick, setPick] = useState(0);
  const ask = useMutation({
    mutationFn: async (body: CvLineRequest) => {
      const now = review(resume).score;
      const { options } = await tailoringApi.cvLine(body);
      return options
        .filter((o) => o.trim() !== body.text)
        .map((o) => ({ text: o, gain: review(apply(resume, f, o)).score - now }))
        .filter((o) => o.gain >= 0)
        .sort((a, b) => b.gain - a.gain);
    },
    onSuccess: () => setPick(0),
  });
  if (!line) return null;
  const options = ask.data ?? [];
  const chosen = options[pick];
  const why = whyNoAnswer(ask.error);
  const noWording =
    ask.isSuccess && options.length === 0
      ? t.none
      : ask.isError
        ? why === 'noUse'
          ? t.none
          : `${aiText.noAnswer[why]} ${t.still}`
        : null;

  return (
    <div className="flex flex-col gap-3 border-t border-line pt-3">
      {options.length > 0 && (
        <fieldset className="flex flex-col gap-1.5">
          <legend className="mb-1.5 text-sm font-medium">{t.pick}</legend>
          {options.map((o, i) => (
            <label
              key={o.text}
              className={cn(
                'flex min-h-11 cursor-pointer items-start gap-2.5 rounded-sm border px-3 py-2.5 text-sm',
                pick === i ? 'border-accent bg-accent-soft' : 'border-line hover:bg-raised',
              )}
            >
              <input
                type="radio"
                name={`ai-${f.id}`}
                checked={pick === i}
                onChange={() => setPick(i)}
                className="mt-0.5 accent-[var(--color-accent)]"
              />
              <span className="min-w-0 flex-1">{o.text}</span>
              {o.gain > 0 && (
                <span className="figure-nums shrink-0 text-ink-3">{fmt(t.worth, { n: o.gain })}</span>
              )}
            </label>
          ))}
        </fieldset>
      )}
      {noWording && (
        <p role="status" className="text-sm text-ink-2">
          {noWording}
        </p>
      )}
      <div className="flex flex-wrap items-center gap-2">
        {chosen && (
          <Button variant="primary" size="sm" icon="check" onClick={() => onAccept(chosen.text)}>
            {text.coach.accept}
          </Button>
        )}
        <Button size="sm" loading={ask.isPending} onClick={() => ask.mutate(line)}>
          {ask.isIdle || ask.isPending ? t.ask : t.again}
        </Button>
      </div>
      <p className="text-sm text-ink-3">{line.kind === 'SUMMARY' ? t.sendsSummary : t.sends}</p>
    </div>
  );
}
