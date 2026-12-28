import { useState } from 'react';
import { Button } from '@/components/ui/Button';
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
    <Panel aria-labelledby="ask-ai" className="flex flex-col gap-3 p-5">
      <h2 id="ask-ai" className="font-semibold">
        {ai.ask}
      </h2>
      <p className="max-w-prose text-sm text-ink-2">
        {ai.what} {ai.copilot} {ai.never}
      </p>
      <p className="max-w-prose text-sm text-ink-3">
        {ai.off} {ai.more}
      </p>
      {/* Two plain buttons: neither answer is pushed. */}
      <div className="flex flex-wrap gap-2">
        <Button size="sm" loading={consent.busy} onClick={() => answer(true)}>
          {ai.allow}
        </Button>
        <Button size="sm" onClick={() => answer(false)}>
          {ai.refuse}
        </Button>
      </div>
    </Panel>
  );
}
