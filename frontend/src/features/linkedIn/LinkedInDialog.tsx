import { useState } from 'react';
import { Button } from '@/components/ui/Button';
import { Dialog } from '@/components/ui/Dialog';
import { Field, Textarea } from '@/components/ui/Field';
import { useToast } from '@/components/ui/toastContext';
import { useProfile } from '@/features/matches/useProfile';
import type { Resume } from '@/features/resume/model';
import { fmt } from '@/i18n/fmt';
import { linkedIn as t } from '@/i18n/linkedIn';
import { LIMITS, linkedInText } from './linkedIn';

/** The two boxes of a LinkedIn profile people leave empty, filled from the CV, to change and copy. */
export function LinkedInDialog({ resume, onClose }: { resume: Resume; onClose: () => void }) {
  const toast = useToast();
  const profile = useProfile();
  const made = linkedInText(resume, profile.data?.preferences.roles);
  const [edits, setEdits] = useState<Partial<typeof made>>({});
  const text = { ...made, ...edits };
  const copy = async (box: keyof typeof text) => {
    try {
      await navigator.clipboard.writeText(text[box]);
      toast.show(fmt(t.copied, { what: t[box] }), 'success');
    } catch {
      toast.show(t.copyFailed, 'error');
    }
  };
  return (
    <Dialog open onClose={onClose} title={t.title} wide>
      <div className="flex flex-col gap-5">
        <p className="text-sm text-ink-2">{t.lede}</p>
        {(['headline', 'about'] as const).map((box) => (
          <div key={box} className="flex flex-col gap-2">
            <Field label={t[box]} hint={fmt(t.room, { n: text[box].length, max: LIMITS[box] })}>
              <Textarea
                dir="auto"
                rows={box === 'headline' ? 2 : 11}
                maxLength={LIMITS[box]}
                value={text[box]}
                onChange={(e) => setEdits({ ...edits, [box]: e.target.value })}
              />
            </Field>
            <Button size="sm" icon="copy" className="w-fit" onClick={() => void copy(box)}>
              {fmt(t.copy, { what: t[box] })}
            </Button>
          </div>
        ))}
        <p className="text-sm text-ink-3">{t.tip}</p>
      </div>
    </Dialog>
  );
}
