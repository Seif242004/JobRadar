import { resume as t } from '@/i18n/resume';

/** What the upload button takes. */
export const CV_FILES =
  'application/pdf,.pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document,.docx,.doc';

/** The chosen CV as a PDF: itself, or a Word file laid out on this device. Throws words for the person. */
export async function asPdf(file: File): Promise<File> {
  const bytes = await file.arrayBuffer();
  // The first bytes say what a file is; its name can be wrong.
  const start = Array.from(new Uint8Array(bytes.slice(0, 4)), (b) => b.toString(16).padStart(2, '0')).join(
    '',
  );
  if (start === 'd0cf11e0') throw new Error(t.readOldWord);
  if (/^(89504e47|ffd8ff|47494638|52494646)/.test(start)) throw new Error(t.readPicture);
  if (start !== '504b0304') return file;
  try {
    const { wordToPdf } = await import('./wordToPdf');
    const pdf = await wordToPdf(bytes, file.name.replace(/\.\w+$/, ''));
    return new File([pdf as BlobPart], file.name.replace(/\.\w+$/, '') + '.pdf', { type: 'application/pdf' });
  } catch {
    throw new Error(t.readWordFailed);
  }
}
