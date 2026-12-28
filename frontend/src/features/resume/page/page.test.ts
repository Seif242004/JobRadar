import { readFileSync } from 'node:fs';
import { familyOf } from './fonts';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';
import { apply, applySafe, review } from '../coach/review';
import { DESIGNS, emptyExperience, emptyProject, emptySkillGroup, resumeToText, type Resume } from '../model';
import { parseResumeText } from '../parse';
import { sampleResume } from '../samples';
import { readDoc } from '../pdfText';
import { layoutOf, makePage, withIdsOf } from './makePage';
import { lineText } from './model';
import { pairUp } from './applyEdits';
import { readPages } from './readPage';

/**
 * The CV page end to end, on real PDFs: read a file, change the CV, make the page, then read that page
 * back as an employer's system would. What comes out must be the CV as changed, in the file's own look.
 */

const DIR = resolve(import.meta.dirname, '../__fixtures__');
const bytesOf = (name: string) => new Uint8Array(readFileSync(resolve(DIR, `${name}.pdf`)));
const font = (url: string) =>
  Promise.resolve(
    new Uint8Array(
      readFileSync(resolve(import.meta.dirname, 'fonts', url.split('/').pop()?.split('?')[0] ?? '')),
    ),
  );

async function open(bytes: Uint8Array) {
  const pdfjs = await import('pdfjs-dist/legacy/build/pdf.mjs');
  const task = pdfjs.getDocument({ data: bytes.slice(), fontExtraProperties: true, verbosity: 0 });
  const doc = await task.promise;
  const resume = parseResumeText(await readDoc(doc));
  const pages = await readPages(doc, pdfjs.OPS);
  void task.destroy();
  return { ...pages, resume };
}

async function load(name: string) {
  const bytes = bytesOf(name);
  const file = await open(bytes);
  const resume: Resume = { ...file.resume, read: structuredClone(file.resume), layout: layoutOf(file) };
  const page = async (r: Resume) => {
    const made = await makePage(r, bytes.slice().buffer, { get: font, read: () => Promise.resolve(file) });
    return { ...made, again: await open(new Uint8Array(made.bytes)) };
  };
  return { file, resume, page };
}

const said = (r: Resume) =>
  resumeToText(r)
    .split('\n')
    .map((l) => l.trim())
    .filter(Boolean);
const change = (r: Resume, edit: (r: Resume) => void) => {
  const next = structuredClone(r);
  edit(next);
  return next;
};

const ONE_COLUMN = ['word-one-page', 'jake-links', 'dense-a', 'dense-b', 'drawn-bullets', 'word-export'];

describe('the fonts of a file', () => {
  it.each([
    ['Inter-Bold', 'inter'],
    ['BAAAAA+Inter', 'inter'],
    ['Inter_18pt-Regular', 'inter'],
    ['International', 'sans'],
    ['CMR10', 'cmu'],
    ['LMRoman10-Regular', 'cmu'],
    ['LMSans8-Regular', 'cmu'],
    ['BAAAAA+Calibri-Bold', 'carlito'],
    ['SFProText-Regular', 'inter'],
  ])('%s is drawn in %s', (font, family) => {
    expect(familyOf({ font, serif: false }).id).toBe(family);
  });
});

describe('a CV that was uploaded', () => {
  it('is the file itself until something changes', async () => {
    const { resume, page } = await load('jake-links');
    const made = await page(resume);
    expect(made.untouched).toBe(true);
    expect(new Uint8Array(made.bytes)).toEqual(bytesOf('jake-links'));
  });

  it.each(ONE_COLUMN)('%s: reworded lines, new dates and a new name land in place', async (name) => {
    const { file, resume, page } = await load(name);
    const next = change(resume, (r) => {
      r.name = 'Nour El Din Hassan';
      const [job] = r.experience;
      if (job) {
        job.role = `Senior ${job.role}`;
        job.end = 'Dec 2026';
        job.bullets[0] = `${job.bullets[0] ?? ''} and measured 35 percent fewer failures across four teams in Cairo`;
      }
      const [skills] = r.skills;
      if (skills) skills.items += ', Terraform, Grafana';
    });
    const made = await page(next);
    expect(made).toMatchObject({ untouched: false, clean: false, reset: [] });
    expect(said(made.again.resume)).toEqual(said(next));
    // Same fonts, same edges, and every line that did not change stands where it stood.
    expect(made.again.flow.left).toBeCloseTo(file.flow.left, 0);
    expect(made.again.flow.lines[0]?.gap).toBeCloseTo(file.flow.lines[0]?.gap ?? 0, 0);
    const places = (f: typeof file) =>
      new Map(f.flow.lines.map((l) => [lineText(l.atoms), l.atoms[0]?.x ?? 0]));
    const after = places(made.again);
    let same = 0;
    for (const [text, x] of places(file)) {
      const now = after.get(text);
      if (now === undefined) continue;
      same += 1;
      expect(now, text).toBeCloseTo(x, 0);
    }
    expect(same).toBeGreaterThan(file.flow.lines.length * 0.6);
  });

  it.each(ONE_COLUMN)('%s: lines, jobs and sections can be added, taken out and moved', async (name) => {
    const { resume, page } = await load(name);
    const next = change(resume, (r) => {
      r.experience[0]?.bullets.splice(1, 1);
      r.experience[0]?.bullets.push('Wrote 12 runbooks that cut on-call questions from 9 to 2 a week');
      r.experience.unshift({
        ...emptyExperience(),
        role: 'Platform Engineer',
        company: 'Horus Cloud',
        start: 'Jan 2027',
        end: 'Present',
        bullets: ['Built a tool that saved 20 hours a month'],
      });
      r.projects.reverse();
      r.skills.push({ ...emptySkillGroup(), label: 'Cloud', items: 'AWS, Azure' });
      r.order = ['projects', ...r.order.filter((k) => k !== 'projects')];
    });
    const made = await page(next);
    expect(made.reset).toEqual([]);
    expect(said(made.again.resume)).toEqual(said(next));
  });

  it.each(['word-one-page', 'jake-links'])(
    '%s: puts a title under the name, and rewords it',
    async (name) => {
      const { file, resume, page } = await load(name);
      const first = await page(change(resume, (r) => void (r.headline = 'Backend Developer')));
      expect(first.reset).toEqual([]);
      const lines = first.again.flow.lines.map((l) => lineText(l.atoms));
      expect(lines[1]).toBe('Backend Developer');
      // The rest of the page stays as it was.
      expect(lines.filter((_, i) => i !== 1)).toEqual(file.flow.lines.map((l) => lineText(l.atoms)));
      expect(first.again.resume.headline).toBe('Backend Developer');
    },
  );

  it('keeps links on their words', async () => {
    const { resume, page } = await load('word-one-page');
    const next = change(resume, (r) => {
      r.links.push({ label: 'salma.example.com', url: 'https://salma.example.com/' });
    });
    const { again } = await page(next);
    expect(again.resume.links).toEqual(next.links);
    expect(again.resume.projects.map((p) => p.link)).toEqual(resume.projects.map((p) => p.link));
  });

  it('moves a two-column file to one column once it is changed', async () => {
    const { resume, page } = await load('two-column');
    expect(resume.layout?.columns).toBe(true);
    const made = await page(change(resume, (r) => void (r.name = 'Nour Hassan')));
    expect(made.clean).toBe(true);
    expect(made.again.problems).toMatchObject({ columns: false, pages: 1 });
    expect(made.again.resume.name).toBe('Nour Hassan');
  });

  it.each(['side-column', 'names-beside'])('%s: the fixed page reads back as the same CV', async (name) => {
    const { resume, page } = await load(name);
    expect(resume.layout?.columns).toBe(true);
    const next = applySafe(change(resume, (r) => void (r.location = 'Giza, Egypt'))).resume;
    const made = await page(next);
    expect(made.clean).toBe(true);
    const jobs = (r: Resume) => r.experience.map((e) => [e.role, e.company, e.start, e.end, e.bullets]);
    expect(jobs(made.again.resume)).toEqual(jobs(next));
    expect(made.again.resume.skills.map((x) => x.items)).toEqual(next.skills.map((x) => x.items));
  });
});

describe('a badly written CV', () => {
  it('is fixed inside its own page, without its picture and private details', async () => {
    const { file, resume, page } = await load('badly-written');
    expect(file.problems.picture).toBe(true);
    expect(resume.name).toBe('Youssef Samir');
    expect(resume.experience[0]?.bullets).toHaveLength(3);
    const before = review(resume).score;
    const { resume: fixed } = applySafe(resume);
    expect(review(fixed).score).toBeGreaterThan(before + 15);

    const made = await page(fixed);
    expect(made).toMatchObject({ clean: false, reset: [] });
    expect(said(made.again.resume)).toEqual(said(fixed));
    const text = made.again.flow.lines.map((l) => lineText(l.atoms)).join('\n');
    expect(text).not.toMatch(/Date of birth|Religion|Marital|Experiance/);
    // The stars and ticks of the file are still there.
    expect(text).toMatch(/★ Experience/);
    expect(text).toMatch(/✔ Canva/);
  });

  it('can move to a clean page that reads the same', async () => {
    const { resume, page } = await load('badly-written');
    const look = review(resume).findings.find((f) => f.target.at === 'look');
    const clean = look ? apply(resume, look) : { ...resume, look: 'clean' as const };
    const made = await page(clean);
    expect(made.clean).toBe(true);
    expect(said(made.again.resume).join(' ')).toContain('Alexandria Business School');
    expect(made.again.resume.experience[0]?.bullets).toEqual(resume.experience[0]?.bullets);
  });
});

describe('matching the lines of two versions', () => {
  it('pairs a reworded line with itself and sees what is new or gone', () => {
    const old = ['Built a booking app in Java', 'Wrote unit tests', 'Fixed login bugs'];
    expect(
      pairUp(old, ['Built a booking app in Java for 90 clinics', 'Fixed login bugs', 'Trained 2 interns']),
    ).toEqual([
      [0, 0],
      [1, -1],
      [2, 1],
      [-1, 2],
    ]);
  });
  it('gives a file read again the ids of the CV being edited', async () => {
    const { resume } = await load('dense-a');
    const again = (await load('dense-a')).resume;
    expect(withIdsOf(again, resume).experience.map((e) => e.id)).toEqual(resume.experience.map((e) => e.id));
  });

  it('names the company on the line that left it out, and keeps the marks of the headings', async () => {
    const { resume, page } = await load('badly-written');
    const f = review(resume).findings.find((x) => x.target.at === 'field' && x.target.field === 'company');
    if (!f) throw new Error('nothing asks for the company');
    const next = apply(resume, f, 'Orbit Trading');
    const made = await page(next);
    expect(made.reset).toEqual([]);
    const lines = made.again.flow.lines.map((l) => lineText(l.atoms));
    expect(lines).toContain('Trainee, Orbit Trading');
    expect(made.again.resume.experience[0]).toMatchObject({ role: 'Trainee', company: 'Orbit Trading' });

    const added = {
      ...next,
      projects: [{ ...emptyProject(), name: 'Stock sheet', bullets: ['Counted 80 items'] }],
    };
    const again = (await page(added)).again.flow.lines.map((l) => lineText(l.atoms));
    expect(again.find((l) => /projects/i.test(l))).toMatch(/^★ Projects ?:$/i);
  });
});

describe('the looks of the clean page', () => {
  it.each(DESIGNS)('%s keeps a full CV on one page and reads back the same', async (design) => {
    const r: Resume = { ...sampleResume('FINANCE'), design };
    const made = await makePage(r, null, { get: font });
    const back = await open(new Uint8Array(made.bytes));
    expect(back.flow.pages).toBe(1);
    const words = (x: Resume) =>
      resumeToText(x)
        .toLowerCase()
        .replace(/[^a-z0-9]+/g, ' ')
        .split(' ')
        .sort()
        .join(' ');
    expect(words(back.resume)).toBe(words(r));
  });
});
