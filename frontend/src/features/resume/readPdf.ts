import { resume as resumeText } from '@/i18n/resume';
import type { Resume } from './model';
import { parseResumeText } from './parse';

/** Reads a PDF on this device and turns it into a CV, or explains why it could not. */
export async function resumeFromPdf(file: File): Promise<Resume> {
  const { pdfLines } = await import('./pdfText');
  const lines = await pdfLines(file);
  if (
    lines
      .map((l) => l.text)
      .join('')
      .trim().length < 40
  )
    throw new Error(resumeText.readEmpty);
  const resume = parseResumeText(lines);
  // What the file said, for setting later changes into its own page.
  return { ...resume, read: structuredClone(resume) };
}
