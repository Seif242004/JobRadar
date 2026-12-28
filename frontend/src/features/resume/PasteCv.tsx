import { useState } from 'react';
import { Button } from '@/components/ui/Button';
import { Dialog } from '@/components/ui/Dialog';
import { Field, Textarea } from '@/components/ui/Field';
import { resume as resumeText } from '@/i18n/resume';
import type { Resume } from './model';
import { parseResumeText } from './parse';
import { mostlyArabic } from './readPdf';

const t = resumeText.paste;

/** A CV from pasted text: read into its parts in this browser, and set on a clean page. */
function resumeFromText(text: string): Resume {
  return { ...parseResumeText(text.split(/\r?\n/)), origin: 'editor', look: 'clean' };
}

export function PasteCv({ onClose, onRead }: { onClose: () => void; onRead: (r: Resume) => void }) {
  const [text, setText] = useState('');
  const [error, setError] = useState<string>();
  const read = () => {
    const wrong = text.trim().length < 40 ? t.short : mostlyArabic(text) ? resumeText.readArabic : null;
    if (wrong) setError(wrong);
    else onRead(resumeFromText(text));
  };
  return (
    <Dialog
      open
      wide
      onClose={onClose}
      title={t.title}
      footer={
        <Button variant="primary" onClick={read}>
          {t.read}
        </Button>
      }
    >
      <div className="flex flex-col gap-4">
        <p className="text-sm text-ink-2">{t.lede}</p>
        <Field label={t.label} error={error}>
          <Textarea
            rows={12}
            dir="auto"
            value={text}
            placeholder={t.placeholder}
            onChange={(e) => {
              setText(e.target.value);
              setError(undefined);
            }}
          />
        </Field>
      </div>
    </Dialog>
  );
}
