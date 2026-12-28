import { resume as resumeText } from '@/i18n/resume';
import type { Resume } from './model';
import { parseResumeText } from './parse';

/** Letters of Arabic script, drawn forms included. A name or a line in Arabic does not make a CV Arabic. */
export function mostlyArabic(text: string): boolean {
  const letters = text.match(/\p{L}/gu)?.length ?? 0;
  return letters > 0 && (text.match(/\p{Script=Arabic}/gu)?.length ?? 0) > letters / 2;
}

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
  if (mostlyArabic(lines.map((l) => l.text).join(''))) throw new Error(resumeText.readArabic);
  const resume = parseResumeText(lines);
  // What the file said, for setting later changes into its own page.
  return { ...resume, read: structuredClone(resume) };
}
