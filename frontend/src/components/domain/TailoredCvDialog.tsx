import { useQuery } from '@tanstack/react-query';
import { useEffect, useMemo } from 'react';
import { Link } from 'react-router';
import { tailoringApi, type CvVersion } from '@/api/tailoring';
import { Dialog } from '@/components/ui/Dialog';
import { Icon } from '@/components/ui/Icon';
import { PdfPages } from '@/features/resume/OriginalPdf';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';

const t = en.cv.view;

/** File name for the download: the job's title, so several tailored CVs stay apart in Downloads. */
export function pdfName(cv: Pick<CvVersion, 'postingTitle' | 'companyName'>): string {
  const job = [cv.postingTitle, cv.companyName].filter(Boolean).join(' - ') || 'tailored';
  return (
    `CV - ${job}`
      .replace(/[\\/:*?"<>|]+/g, ' ')
      .replace(/\s+/g, ' ')
      .trim()
      .slice(0, 90) + '.pdf'
  );
}

/**
 * A tailored CV, shown as the page an employer gets: drawn from the stored PDF, with what it covers
 * and which skills the job names that the CV does not. The download is a plain link to bytes already
 * here, so it works on phones that block a new tab opened after a wait.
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
  const href = useMemo(() => (pdf.data ? URL.createObjectURL(pdf.data.blob) : null), [pdf.data]);
  useEffect(
    () => () => {
      if (href) URL.revokeObjectURL(href);
    },
    [href],
  );

  const title = cv?.postingTitle ?? en.cv.openPosting;
  return (
    <Dialog
      open={cv !== null}
      onClose={onClose}
      title={t.title}
      wide
      footer={
        <>
          {href && cv && (
            <a
              href={href}
              download={pdfName(cv)}
              className="inline-flex h-10 items-center justify-center gap-2 rounded-sm bg-accent px-4 font-medium text-accent-ink hover:bg-accent-strong pointer-coarse:h-11"
            >
              <Icon name="download" size={16} />
              {t.download}
            </a>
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
            <p className="text-sm text-danger">{cv.error ?? en.cv.failed}</p>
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
