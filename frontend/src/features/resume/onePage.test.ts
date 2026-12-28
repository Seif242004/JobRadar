import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { beforeAll, describe, expect, it } from 'vitest';
import type { CvPlan } from '@/api/tailoring';
import { DESIGNS, filled, resumeToText, type Resume } from './model';
import { cutsOf, tailorToOnePage } from './onePage';
import { countPages, layoutOf, makePage } from './page/makePage';
import type { Flow } from './page/model';
import { readPages } from './page/readPage';
import { paginate } from './page/writePdf';
import { parseResumeText } from './parse';
import { readDoc } from './pdfText';
import { jobKeywords, type JobForTailoring } from './tailor';
import { fitWord } from './word/fitWord';
import { wordToPdf } from './word/wordToPdf';

/**
 * Two pages are never allowed for a tailored CV. The sample is an invented CV that fills its page to the
 * last line, which is where one more line, or another layout of the same text, starts a second page.
 */

const font = (url: string) =>
  Promise.resolve(
    new Uint8Array(
      readFileSync(resolve(import.meta.dirname, 'page/fonts', url.split('/').pop()?.split('?')[0] ?? '')),
    ),
  );

async function open(bytes: Uint8Array) {
  const pdfjs = await import('pdfjs-dist/legacy/build/pdf.mjs');
  const task = pdfjs.getDocument({ data: bytes.slice(), fontExtraProperties: true, verbosity: 0 });
  const doc = await task.promise;
  const resume = parseResumeText(await readDoc(doc));
  const read = await readPages(doc, pdfjs.OPS);
  const pages = doc.numPages;
  void task.destroy();
  return { ...read, resume, pages };
}
type Opened = Awaited<ReturnType<typeof open>>;

const asUploaded = (file: Opened): Resume => ({
  ...file.resume,
  read: structuredClone(file.resume),
  layout: layoutOf(file),
});

const JOBS: Record<string, JobForTailoring> = {
  java: {
    title: 'Junior Java Backend Developer (Fresh Graduates)',
    company: 'Nile Digital Financial Services',
    text: 'Java, Spring Boot, PostgreSQL, Docker, Kubernetes, REST APIs, Kafka, CI/CD and Python.',
  },
  data: {
    title: 'Data Analyst',
    company: 'Orbit Foods',
    text: 'SQL, Python, Power BI, Excel, statistics, dashboards, pandas and Airflow.',
  },
  cloud: {
    title: 'Cloud Engineer',
    company: 'Lotus Telecom',
    text: 'AWS, Terraform, Kubernetes, Ansible, Prometheus, WebSockets, Linux and Grafana.',
  },
};
const java = JOBS.java!;

let bytes: Uint8Array;
let file: Opened;
let base: Resume;
let main: Resume;
beforeAll(async () => {
  bytes = new Uint8Array(readFileSync(resolve(import.meta.dirname, '__fixtures__/full-page.pdf')));
  file = await open(bytes);
  base = asUploaded(file);
  main = structuredClone(file.resume);
  main.experience.forEach((e) =>
    e.bullets.push(
      'Ran Kafka, Docker and Kubernetes for Java and Spring Boot services on AWS with Terraform',
    ),
  );
  main.skills.forEach((s) => (s.items += ', Kubernetes Operators, Kafka Streams, Spring Cloud, Statistics'));
});

/** Tailors, and reads both files back the way an employer's system would. */
async function tailor(
  cv: Resume,
  job: JobForTailoring,
  {
    from,
    plan = null,
    uses = main,
  }: { from?: { bytes: ArrayBuffer; read: Opened }; plan?: CvPlan | null; uses?: Resume | null } = {},
) {
  const made = await tailorToOnePage(
    { base: cv, main: uses, job, plan, file: from?.bytes ?? null },
    { get: font, ...(from && { read: () => Promise.resolve(from.read) }) },
  );
  const pdf = await open(new Uint8Array(made.page.bytes));
  const word = await open(await wordToPdf(made.word.buffer, 'cv', font));
  return { ...made, pdf, wordPages: word.pages, wordSays: word.resume };
}
const uploaded = () => ({ bytes: bytes.slice().buffer, read: file });
const bulletsOf = (r: Resume) => [...r.experience, ...r.projects].flatMap((e) => filled(e.bullets));

/** The same person with every project again, some rounds over: more than one page can hold. */
const tooMuch = (rounds = 1): Resume => ({
  ...base,
  projects: [
    ...base.projects,
    ...Array.from({ length: rounds }, (_, i) => i + 2).flatMap((n) =>
      base.projects.map((p) => ({
        ...p,
        id: `${p.id}-${n}`,
        name: `${p.name} ${n}`,
        bullets: p.bullets.map((b) => `${b} Round ${n} of it.`),
      })),
    ),
  ],
});

describe('a tailored CV is one page', () => {
  it('starts from a sample that is full to its last line', () => {
    expect(file.pages).toBe(1);
    const total = file.flow.lines.reduce((s, l) => s + l.gap, 0);
    expect(total).toBeGreaterThan(file.flow.pageHeight * 0.95);
  });

  it.each(Object.keys(JOBS))('in the look of the uploaded file, and in Word: %s', async (name) => {
    const made = await tailor(base, JOBS[name]!, { from: uploaded() });
    expect(made.pdf.pages).toBe(1);
    expect(made.page).toMatchObject({ pages: 1, clean: false });
    expect(made.wordPages).toBe(1);
    // The page was full, not too full: nothing has to go.
    expect(made.leftOut).toEqual([]);
    expect(made.changes.length).toBeGreaterThan(0);
  });

  it.each(DESIGNS.flatMap((d) => Object.keys(JOBS).map((j) => [d, j] as const)))(
    'on the %s page of a CV without its file, and in Word: %s',
    async (design, name) => {
      const made = await tailor({ ...base, design }, JOBS[name]!);
      expect(made.page.clean).toBe(true);
      expect(made.pdf.pages).toBe(1);
      expect(made.wordPages).toBe(1);
      expect(made.leftOut).toEqual([]);
      expect(bulletsOf(made.wordSays)).toHaveLength(bulletsOf(base).length);
    },
  );

  it('with an AI plan whose summary is longer than the old one', async () => {
    const plan: CvPlan = {
      skills: [],
      entries: [],
      summary: `${base.summary.slice(0, -1)} and a clear head when things break at night in production.`,
      model: 'nvidia/test',
      notes: [],
    };
    for (const from of [uploaded(), undefined]) {
      const made = await tailor(base, java, { plan, ...(from && { from }) });
      expect([made.pdf.pages, made.wordPages, made.page.pages]).toEqual([1, 1, 1]);
    }
  });

  it('from an uploaded file of two pages', async () => {
    const two = await makePage({ ...tooMuch(), look: 'clean' }, null, { get: font });
    const read = await open(new Uint8Array(two.bytes));
    expect(read.pages).toBe(2);
    const made = await tailor(asUploaded(read), java, { from: { bytes: two.bytes, read }, uses: null });
    expect(made.pdf.pages).toBe(1);
    expect(made.wordPages).toBe(1);
    expect(made.leftOut.length).toBeGreaterThan(0);
  });
});

describe('a CV with more than a page of text', () => {
  it('leaves out what says least about the job, says so, and invents nothing', async () => {
    const cv = tooMuch();
    const made = await tailor(cv, java, { uses: null });
    expect([made.pdf.pages, made.wordPages]).toEqual([1, 1]);
    expect(made.leftOut.length).toBeGreaterThan(0);

    const before = bulletsOf(cv);
    const after = bulletsOf(made.resume);
    // Every line is either on the page or on the list, and none is both.
    expect([...after, ...made.leftOut.map((x) => x.text)].sort()).toEqual([...before].sort());
    for (const line of made.leftOut) {
      expect(line.where).not.toBe('');
      expect(resumeToText(made.pdf.resume)).not.toContain(line.text);
    }
    // The jobs, the summary and the strongest line for this job stay.
    expect(made.resume.experience.map((e) => e.company)).toEqual(cv.experience.map((e) => e.company));
    expect(made.resume.summary).toBe(cv.summary);
    expect(after).toContain(before[0]);
    // The CV itself is as it was.
    expect(cv).toEqual(tooMuch());
  });

  it('stays on one page with three pages of text', async () => {
    const made = await tailor(tooMuch(3), java, { uses: null });
    expect([made.pdf.pages, made.wordPages]).toEqual([1, 1]);
  });

  it('leaves out no more than it must', async () => {
    const cv = tooMuch();
    const made = await tailor(cv, java, { uses: null });
    const back = made.leftOut.at(-1)!;
    const fuller = {
      ...made.resume,
      projects: made.resume.projects.map((p) =>
        p.name === back.where ? { ...p, bullets: [...p.bullets, back.text] } : p,
      ),
    };
    expect(bulletsOf(fuller).length).toBe(bulletsOf(made.resume).length + 1);
    const fits = (await countPages(fuller, null, { get: font })) === 1 && (await fitWord(fuller, font)).fits;
    expect(fits).toBe(false);
  });

  it('keeps one bullet for every entry until no other bullet is left', () => {
    const cuts = cutsOf(base, jobKeywords(java));
    const firstWhole = cuts.findIndex((c) => !c.bullet);
    const bullets = cuts.slice(0, firstWhole);
    expect(cuts.slice(firstWhole).every((c) => !c.bullet)).toBe(true);
    for (const e of [...base.experience, ...base.projects])
      expect(bullets.filter((c) => c.id === e.id)).toHaveLength(e.bullets.length - 1);
    // Projects go before a section of its own kind, and jobs last.
    const kinds = cuts.slice(firstWhole).map((c) => c.part);
    expect(kinds).toEqual([...kinds].sort((a, b) => ORDER.indexOf(a) - ORDER.indexOf(b)));
  });
});
const ORDER = ['projects', 'extra', 'experience'];

describe('a page that is tightened to fit', () => {
  it('keeps its last heading and the line under it', () => {
    const line = (gap: number, rule = false) => ({
      atoms: [],
      rules: rule ? [{ x: 0, width: 1, dy: 0, thickness: 1, color: '#000000' }] : [],
      gap,
    });
    // 40 lines, then a heading with one line, 3% too long: at the full spacing the heading would not fit.
    const lines = [line(40), ...Array.from({ length: 40 }, () => line(18)), line(20, true), line(20)];
    const total = lines.reduce((s, l) => s + l.gap, 0);
    const flow: Flow = {
      pageWidth: 595,
      pageHeight: 842,
      left: 0,
      right: 500,
      bottom: total * 0.97,
      pages: 1,
      lines,
    };
    expect(paginate(flow)).toHaveLength(1);
  });
});
