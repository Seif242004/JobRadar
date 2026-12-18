import type { CvVersion } from '@/api/tailoring';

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
