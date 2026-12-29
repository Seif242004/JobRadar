import { useState } from 'react';
import { Button } from '@/components/ui/Button';
import { Disclosure } from '@/components/ui/Disclosure';
import { Panel } from '@/components/ui/Page';
import { ai } from '@/i18n/ai';
import { useAiConsent } from './useAiConsent';

const ANSWERED = 'jobradar.ai.asked.v1';
const answered = () => {
  try {
    return localStorage.getItem(ANSWERED) !== null;
  } catch {
    return false;
  }
};

/** Asks once whether the AI may read the CV. Either answer puts the question away; Settings keeps the switch. */
export function AskForCv() {
  const consent = useAiConsent();
  const [gone, setGone] = useState(answered);
  if (!consent.known || consent.on || gone) return null;
  const answer = (yes: boolean) => {
    if (yes) consent.set(true);
    else {
      setGone(true);
      try {
        localStorage.setItem(ANSWERED, 'no');
      } catch {
        // Without storage the question comes back on the next visit.
      }
    }
  };
  return (
    <Panel aria-labelledby="ask-ai" className="flex flex-col gap-3 p-4 pb-2 sm:p-5 sm:pb-3">
      <h2 id="ask-ai" className="font-semibold">
        {ai.ask}
      </h2>
      {/* Who gets it and what is sent stays in sight; the rest is one tap away. */}
      <p className="max-w-prose text-sm text-ink-2">{ai.short}</p>
      {/* Two plain buttons: neither answer is pushed. */}
      <div className="flex flex-wrap gap-2">
        <Button size="sm" loading={consent.busy} onClick={() => answer(true)}>
          {ai.allow}
        </Button>
        <Button size="sm" onClick={() => answer(false)}>
          {ai.refuse}
        </Button>
      </div>
      <Disclosure summaryClass="text-sm font-medium text-ink-2" summary={ai.details}>
        <div className="flex max-w-prose flex-col gap-2 pt-1 pb-1 text-sm text-ink-3">
          <p>
            {ai.what} {ai.copilot} {ai.never}
          </p>
          <p>{ai.logged}</p>
          <p>
            {ai.off} {ai.more}
          </p>
        </div>
      </Disclosure>
    </Panel>
  );
}
