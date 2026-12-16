import { useState } from 'react';
import { tailoringApi, type CvVersion } from '@/api/tailoring';
import { useToast } from '@/components/ui/toastContext';
import { messageOf } from '@/lib/http/errors';
import { cn } from '@/lib/cn';
import { Icon } from '@/components/ui/Icon';

/**
 * Opens a tailored CV's PDF. A presigned object-storage URL opens directly; otherwise the PDF is
 * fetched through the gateway with the access token (a plain link could not send it).
 */
export function PdfLink({
  cv,
  label,
  className,
}: {
  cv: Pick<CvVersion, 'id' | 'pdfUrl'>;
  label: string;
  className?: string;
}) {
  const toast = useToast();
  const [busy, setBusy] = useState(false);
  const classes = cn(
    'inline-flex items-center gap-1 font-medium text-accent-strong hover:underline disabled:opacity-60',
    className,
  );
  if (cv.pdfUrl && /^https?:\/\//.test(cv.pdfUrl)) {
    return (
      <a className={classes} href={cv.pdfUrl} target="_blank" rel="noopener noreferrer">
        <Icon name="file" size={14} />
        {label}
      </a>
    );
  }
  return (
    <button
      type="button"
      className={classes}
      disabled={busy}
      onClick={() => {
        setBusy(true);
        tailoringApi
          .pdf(cv.id)
          .then((blob) => {
            const url = URL.createObjectURL(blob);
            window.open(url, '_blank', 'noopener');
            window.setTimeout(() => {
              URL.revokeObjectURL(url);
            }, 60_000);
          })
          .catch((error: unknown) => {
            toast.show(messageOf(error), 'error');
          })
          .finally(() => {
            setBusy(false);
          });
      }}
    >
      <Icon name="file" size={14} />
      {label}
    </button>
  );
}
