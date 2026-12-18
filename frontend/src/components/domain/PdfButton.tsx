import { useState, type ComponentProps } from 'react';
import { Button } from '@/components/ui/Button';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { deliverFile } from '@/lib/files/deliver';

const t = en.pdf;

type Props = Omit<ComponentProps<typeof Button>, 'onClick' | 'loading'> & {
  filename: string;
  /** The bytes, when they are already here; then the tap goes straight to the share sheet. */
  blob?: Blob | null | undefined;
  /** Fetches the bytes when they are not here yet. */
  load?: () => Promise<Blob>;
  /** What to do when the PDF cannot be made, such as opening print. */
  onFailed?: () => void;
};

/**
 * Downloads a PDF on a computer and opens the share sheet on an iPhone ("Save to Files"). If the
 * bytes had to be fetched first and Safari no longer counts the tap, the button asks for one more.
 */
export function PdfButton({ filename, blob, load, onFailed, children, ...rest }: Props) {
  const toast = useToast();
  const [busy, setBusy] = useState(false);
  const [held, setHeld] = useState<Blob | null>(null);

  const click = async () => {
    let bytes = held ?? blob ?? null;
    if (!bytes) {
      if (!load) return;
      setBusy(true);
      try {
        bytes = await load();
      } catch {
        setBusy(false);
        if (onFailed) onFailed();
        else toast.show(t.failed, 'error');
        return;
      }
      setBusy(false);
    }
    const outcome = await deliverFile(bytes, filename);
    setHeld(outcome === 'needs-tap' ? bytes : null);
  };

  return (
    <Button {...rest} loading={busy} onClick={() => void click()}>
      {busy ? t.preparing : held ? t.tapToSave : children}
    </Button>
  );
}
