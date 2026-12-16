import { describe, expect, it } from 'vitest';
import type { Resume } from './model';
import { parseResumeText } from './parse';
import { readDoc, type PdfDoc } from './pdfText';
import drawn from './__fixtures__/drawn-bullets.pdf?inline';
import jake from './__fixtures__/jake-links.pdf?inline';
import twoColumn from './__fixtures__/two-column.pdf?inline';
import word from './__fixtures__/word-export.pdf?inline';

const FILES: Record<string, string> = {
  'jake-links.pdf': jake,
  'word-export.pdf': word,
  'drawn-bullets.pdf': drawn,
  'two-column.pdf': twoColumn,
};

/** The fixture's bytes, from the data URL that Vite inlines. */
function bytes(name: string): Uint8Array {
  const url = FILES[name] ?? '';
  const bin = atob(url.slice(url.indexOf(',') + 1));
  return Uint8Array.from(bin, (c) => c.charCodeAt(0));
}

/**
 * Real PDFs, read the way the browser reads them (pdf.js, link annotations and font names), then
 * parsed. scripts/make-cv-fixtures.py builds three of them; word-export.pdf is
 * scripts/cv-fixtures/word-export.md turned into a .docx by pandoc and printed to PDF by LibreOffice.
 */
async function read(name: string): Promise<Resume> {
  const pdfjs = await import('pdfjs-dist/legacy/build/pdf.mjs');
  const task = pdfjs.getDocument({ data: bytes(name), fontExtraProperties: true, verbosity: 0 });
  try {
    const doc: PdfDoc = await task.promise;
    return parseResumeText(await readDoc(doc));
  } finally {
    void task.destroy();
  }
}

describe('CV import from real PDFs', () => {
  it("Jake's layout: hyperlinked header words keep their addresses, wrapped bullets stay whole", async () => {
    const r = await read('jake-links.pdf');
    expect(r.name).toBe('Omar Farouk');
    expect(r.email).toBe('omar.farouk@example.com');
    expect(r.phone).toBe('+20 111 222 3333');
    expect(r.links).toEqual([
      { label: 'LinkedIn', url: 'https://www.linkedin.com/in/omar-farouk-dev' },
      { label: 'GitHub', url: 'https://github.com/omarfarouk-dev' },
      { label: 'Portfolio', url: 'https://omarfarouk.dev/' },
    ]);
    expect(r.education).toHaveLength(1);
    expect(r.education[0]).toMatchObject({
      school: 'Cairo Institute of Technology',
      location: 'Cairo, Egypt',
      degree: 'Bachelor of Science in Computer Engineering',
      start: 'Sep. 2022',
      end: 'Jun. 2027',
    });
    expect(r.experience.map((e) => [e.role, e.company, e.location, e.end])).toEqual([
      ['Backend Engineering Intern', 'Delta Payments', 'Cairo, Egypt', 'Sep. 2026'],
      ['Student Developer', 'University Robotics Club', 'Cairo, Egypt', 'Present'],
    ]);
    expect(r.experience[0]?.bullets).toHaveLength(2);
    // Two projects, even though a wrapped line starts with a capital ("GitHub Actions").
    expect(r.projects.map((p) => [p.name, p.tech, p.link, p.bullets.length])).toEqual([
      ['Pathfinder', 'C++, OpenGL, GLSL', 'https://github.com/omarfarouk-dev/pathfinder', 2],
      ['Study Buddy', 'Python, FastAPI, React', 'https://github.com/omarfarouk-dev/study-buddy', 1],
    ]);
    expect(r.projects[0]?.bullets[1]).toMatch(/sanitizers enabled through GitHub Actions$/);
    expect(r.skills.map((s) => s.label)).toEqual(['Languages', 'Frameworks', 'Developer Tools']);
  });

  it('a Word export: links on text, places after the company, bullets with a tab', async () => {
    const r = await read('word-export.pdf');
    expect(r.name).toBe('Yara Samir');
    expect(r.location).toBe('Cairo, Egypt');
    expect(r.links).toEqual([
      { label: 'linkedin.com/in/yarasamir', url: 'https://www.linkedin.com/in/yarasamir' },
      { label: 'GitHub', url: 'https://github.com/yarasamir' },
    ]);
    expect(r.experience).toHaveLength(1);
    expect(r.experience[0]).toMatchObject({
      role: 'Frontend Developer Intern',
      company: 'Orbit Labs',
      location: 'Cairo, Egypt',
      start: 'Feb 2026',
      end: 'May 2026',
    });
    expect(r.experience[0]?.bullets[0]).toMatch(/over six weeks of A\/B testing$/);
    expect(r.projects.map((p) => [p.name, p.tech, p.link])).toEqual([
      ['Recipe Finder', 'Next.js, Supabase', 'https://github.com/yarasamir/recipe-finder'],
      ['Weather Widget', 'Vue, OpenWeather API', ''],
    ]);
    expect(r.education[0]).toMatchObject({ school: 'Cairo University', degree: 'BSc Computer Science' });
  });

  it('bullets drawn as shapes are still bullets, and upper-case names are tidied', async () => {
    const r = await read('drawn-bullets.pdf');
    expect(r.name).toBe('Laila Mostafa');
    expect(r.links).toEqual([{ label: 'github.com/lailam', url: 'https://github.com/lailam' }]);
    expect(r.experience.map((e) => [e.role, e.company, e.start, e.end, e.bullets.length])).toEqual([
      ['Data Engineering Working Student', 'Nile Analytics', '04/2026', 'Present', 2],
      ['Teaching Assistant', 'Alexandria University', '09/2025', '03/2026', 1],
    ]);
    expect(r.projects.map((p) => [p.name, p.end, p.bullets.length])).toEqual([
      ['Transit Delay Predictor', '2026', 2],
      ['Kafka Order Pipeline', '2025', 1],
    ]);
    expect(r.projects[0]?.link).toBe('https://github.com/lailam/transit-delays');
  });

  it('two columns are read one at a time', async () => {
    const r = await read('two-column.pdf');
    expect(r).toMatchObject({
      name: 'Karim Adel',
      email: 'karim.adel@example.com',
      phone: '+20 122 333 4444',
      location: 'Giza, Egypt',
    });
    expect(r.links).toEqual([{ label: 'LinkedIn profile', url: 'https://linkedin.com/in/karim-adel' }]);
    expect(r.experience.map((e) => [e.role, e.company, e.bullets.length])).toEqual([
      ['Software Engineer Intern', 'Cloudline', 2],
    ]);
    expect(r.projects.map((p) => p.name)).toEqual(['Budget Tracker', 'Chess Engine']);
    expect(r.skills).toEqual([
      expect.objectContaining({
        label: 'Skills',
        items: 'Java, Kotlin, Spring Boot, PostgreSQL, AWS, Terraform',
      }),
    ]);
    expect(r.education[0]).toMatchObject({
      school: 'Giza Technical University',
      degree: 'BSc in Computer Science',
    });
  });
});
