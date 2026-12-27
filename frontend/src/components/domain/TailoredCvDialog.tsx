import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router';
import { tailoringApi, type CvVersion } from '@/api/tailoring';
import { Dialog } from '@/components/ui/Dialog';
import { Icon } from '@/components/ui/Icon';
import { PdfPages } from '@/features/resume/OriginalPdf';
import { cv as cvText } from '@/i18n/cv';
import { fmt } from '@/i18n/fmt';
import { PdfButton } from './PdfButton';
import { pdfName } from './pdfName';

const t = cvText.view;

/**
 * A tailored CV, shown as the page an employer gets: drawn from the stored PDF, with what it covers
 * and which skills the job names that the CV does not. The bytes are already here when the person
 * taps download, so an iPhone opens its share sheet ("Save to Files") instead of doing nothing.
 */
export function TailoredCvDialog({ cv, onClose }: { cv: CvVersion | null; onClose: () => void }) {
  const ready = cv?.status === 'READY';
  const pdf = useQuery({
    queryKey: ['cv', 'pdf', cv?.id ?? ''],
    queryFn: async () => {
      const blob = await tailoringApi.pdf(cv?.id ?? '');
      return { blob, bytes: await blob.arrayBuffer() };
    },
    enabled: Boolean(cv && ready),
    staleTime: Infinity,
  });
  const title = cv?.postingTitle ?? cvText.openPosting;
  return (
    <Dialog
      open={cv !== null}
      onClose={onClose}
      title={t.title}
      wide
      footer={
        <>
          {pdf.data && cv && (
            <PdfButton variant="primary" icon="download" filename={pdfName(cv)} blob={pdf.data.blob}>
              {t.download}
            </PdfButton>
          )}
        </>
      }
    >
      {cv && (
        <div className="flex flex-col gap-4">
          <div className="flex flex-col gap-1">
            <Link to={`/postings/${cv.postingId}`} className="font-medium text-ink hover:underline">
              {cv.companyName ? `${title} · ${cv.companyName}` : title}
            </Link>
            {cv.atsScore != null && (
              <p className="text-sm text-ink-2">{fmt(t.score, { n: Math.round(cv.atsScore) })}</p>
            )}
          </div>

          <KeywordChips label={t.covers} items={cv.matchedKeywords.slice(0, 14)} tone="found" />
          {cv.missingKeywords.length > 0 ? (
            <div className="flex flex-col gap-1.5">
              <KeywordChips label={t.notYet} items={cv.missingKeywords.slice(0, 10)} tone="missing" />
              <p className="text-sm text-ink-3">
                {t.notYetHint}{' '}
                <Link to="/cv?tab=bullets" className="font-medium text-accent-strong hover:underline">
                  {t.openBullets}
                </Link>
              </p>
            </div>
          ) : (
            <p className="text-sm text-ink-2">{t.allCovered}</p>
          )}

          {cv.status === 'FAILED' ? (
            <p className="text-sm text-danger">{cv.error ?? cvText.failed}</p>
          ) : !ready || pdf.isPending ? (
            <p className="text-sm text-ink-3" role="status">
              {t.drawing}
            </p>
          ) : pdf.isError ? (
            <p className="text-sm text-ink-3">{t.drawFailed}</p>
          ) : (
            <PdfPages bytes={pdf.data.bytes} label={t.title} />
          )}
        </div>
      )}
    </Dialog>
  );
}

function KeywordChips({ label, items, tone }: { label: string; items: string[]; tone: 'found' | 'missing' }) {
  if (items.length === 0) return null;
  return (
    <div className="flex flex-col gap-1.5">
      <h3 className="text-sm font-medium text-ink-2">{label}</h3>
      <ul className="flex flex-wrap gap-1.5">
        {items.map((k) => (
          <li
            key={k}
            className={
              tone === 'found'
                ? 'inline-flex items-center gap-1 rounded-sm border border-line px-2 py-0.5 text-sm text-ink'
                : 'inline-flex items-center gap-1 rounded-sm border border-line px-2 py-0.5 text-sm text-hot'
            }
          >
            <Icon name={tone === 'found' ? 'check' : 'x'} size={12} />
            {k}
          </li>
        ))}
      </ul>
    </div>
  );
}
