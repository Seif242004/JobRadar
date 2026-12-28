import { describe, expect, it } from 'vitest';
import { emptyResume, resumeToText, type Resume } from '../model';
import { sampleResume } from '../samples';
import { apply, applySafe, POINTS, readDate, review, type Finding } from './review';

const FIELDS = ['TECH', 'FINANCE', 'BUSINESS', 'MECHATRONICS'] as const;

/** A CV as badly written ones are: first person, no verbs, no numbers, slips, a date of birth. */
function poor(): Resume {
  const r = emptyResume();
  r.name = 'Youssef Samir';
  r.email = 'youssef@example.com';
  r.phone = '0100 000 0000';
  r.summary = 'Motivated and hard-working business student looking for a job in a reputable company.';
  r.education = [
    {
      id: 'edu',
      school: 'Alexandria Business School',
      location: '',
      degree: 'Bachlor of Business',
      start: '2022',
      end: 'Jun 2026',
      details: '',
    },
  ];
  r.experience = [
    {
      id: 'old',
      role: 'Sales Trainee',
      company: 'Rayan',
      team: '',
      location: '',
      start: '06/2025',
      end: '08/2025',
      bullets: ['selling products to customers in the branch', 'Helped the team'],
    },
    {
      id: 'new',
      role: 'Marketing Intern',
      company: 'Lamsa',
      team: '',
      location: '',
      start: 'Jul 2026',
      end: 'Sep 2026',
      bullets: [
        'I was making posts on facebook and instagram for the company',
        'Responsible for the store and recieving the goods',
      ],
    },
  ];
  r.skills = [{ id: 'skl', label: '', items: 'canva, excel, team player' }];
  r.extra = [{ id: 'per', heading: 'Personal', text: 'Date of birth: 12/4/2003\nArabic, English' }];
  return r;
}

const spent = (r: Resume) => review(r).findings.reduce((s, f) => s + f.cost, 0);
const find = (r: Resume, test: (f: Finding) => boolean) => review(r).findings.find(test)!;

describe('the score', () => {
  it('is 100 minus what the findings cost, and the checks add up to 100', () => {
    expect(Object.values(POINTS).reduce((a, b) => a + b, 0)).toBe(100);
    for (const r of [poor(), emptyResume(), ...FIELDS.map((f) => sampleResume(f))]) {
      const { score, findings, left } = review(r);
      const total = 100 - spent(r);
      if (findings.length) expect(Math.abs(score - total)).toBeLessThanOrEqual(1);
      for (const [id, n] of Object.entries(left)) expect(n, id).toBeGreaterThanOrEqual(0);
    }
  });

  it('is only 100 when nothing is left to fix', () => {
    const r = poor();
    expect(review(r).score).toBeLessThan(65);
    expect(review(emptyResume()).score).toBeLessThan(25);
    for (const f of FIELDS) {
      const { score, findings } = review(sampleResume(f));
      expect(score === 100).toBe(findings.length === 0);
      expect(score).toBeGreaterThanOrEqual(88);
    }
  });

  it('names a place, a reason and a way out for every point lost', () => {
    for (const f of review(poor()).findings) {
      expect(f.place).not.toBe('');
      expect(f.why).not.toBe('');
      expect(f.cost).toBeGreaterThan(0);
    }
  });
});

describe('fixing', () => {
  it('raises the score with every fix it makes on its own, and says nothing new', () => {
    const before = poor();
    const { resume, fixed } = applySafe(before);
    expect(fixed).toBeGreaterThan(5);
    expect(review(resume).score).toBeGreaterThan(review(before).score + 10);
    const numbers = (r: Resume) => (resumeToText(r).match(/\d+/g) ?? []).length;
    expect(numbers(resume)).toBeLessThanOrEqual(numbers(before));
    expect(resume.experience.map((e) => e.id)).toEqual(['new', 'old']);
    expect(resume.experience[1]).toMatchObject({ start: 'Jun 2025', end: 'Aug 2025' });
    expect(resume.education[0]).toMatchObject({ degree: 'Bachelor of Business', start: '2022', end: '2026' });
    expect(resume.experience[0]?.bullets[0]).toBe('Made posts on Facebook and Instagram for the company');
    expect(resume.extra[0]?.text).toBe('Arabic, English');
    // The CV that came in is left as it was.
    expect(before).toEqual(poor());
  });

  it('never makes a change that needs the person on its own', () => {
    const { resume } = applySafe(poor());
    expect(resume.summary).toContain('hard-working');
    expect(resume.skills[0]?.items).toBe('Canva, Excel, Team player');
    const left = review(resume).findings.map((f) => f.how.kind);
    expect(left).toContain('number');
  });

  it('takes a badly written CV to 100 once the questions are answered', () => {
    let r = applySafe(poor()).resume;
    for (let i = 0; i < 60; i++) {
      const f = review(r).findings[0];
      if (!f) break;
      const { how } = f;
      if (how.kind === 'edit') {
        // Room for one more thing: a project, as the person would add in the editor.
        const id = `project-${i}`;
        r = {
          ...r,
          projects: [
            ...r.projects,
            {
              id,
              name: `Career fair ${2020 + i}`,
              tech: '',
              kind: '',
              link: '',
              start: '',
              end: '2025',
              bullets: [
                'Planned the fair with 6 students and invited 18 companies to it',
                'Raised EGP 40,000 from 5 sponsors in two months',
              ],
            },
          ],
        };
        continue;
      }
      const answer =
        how.kind === 'choose'
          ? how.options[0]
          : how.kind === 'number'
            ? `${how.options[0]?.before ?? ''}25${how.options[0]?.after ?? ''}`
            : how.kind === 'dates'
              ? 'Jun 2026 – Aug 2026'
              : how.kind === 'write'
                ? f.target.at === 'link'
                  ? 'linkedin.com/in/youssef'
                  : f.target.at === 'contact'
                    ? 'Alexandria, Egypt'
                    : f.target.at === 'field' && f.target.field === 'company'
                      ? 'Nile Stores'
                      : `${['Counted', 'Checked', 'Packed', 'Labelled'][i % 4] ?? ''} the stock of the branch every week and reported ${i + 2} gaps to the manager`
                : undefined;
      const next = apply(r, f, answer);
      expect(next, f.title).not.toEqual(r);
      r = next;
    }
    expect(review(r).findings.map((f) => f.title)).toEqual([]);
    expect(review(r).score).toBe(100);
  });

  it('asks for a number and puts it where it reads well', () => {
    const f = find(applySafe(poor()).resume, (x) => x.how.kind === 'number');
    expect(f.how.kind === 'number' && f.how.options.length).toBeGreaterThan(1);
    expect(f.how.kind === 'number' && f.how.options.every((o) => !/\d/.test(o.after))).toBe(true);
  });

  it('moves on to the next line when one has no number, and keeps the cost', () => {
    const r = applySafe(poor()).resume;
    const first = find(r, (f) => f.check === 'quantified');
    const next = { ...r, skipped: [first.id] };
    const after = review(next).findings.filter((f) => f.check === 'quantified');
    expect(after.some((f) => !f.skipped && f.before !== first.before)).toBe(true);
    expect(review(next).score).toBe(review(r).score);
  });

  it('suggests a skills section only from what the CV already names', () => {
    const r = sampleResume();
    r.skills = [];
    const f = find(r, (x) => x.target.at === 'addSkills');
    const items = f.how.kind === 'swap' ? f.how.after.split(', ') : [];
    expect(items.length).toBeGreaterThan(2);
    const text = resumeToText(r).toLowerCase();
    for (const s of items) expect(text).toContain(s.toLowerCase());
    expect(apply(r, f).skills).toHaveLength(1);
  });
});

describe('the layout of an uploaded file', () => {
  const page = {
    columns: true,
    picture: true,
    panels: false,
    untitled: false,
    smallest: 10,
    pages: 1,
    header: ['Religion : Muslim'],
  };
  it('costs points until the page is set again', () => {
    const r = { ...sampleResume(), layout: page };
    const costs = review(r).findings.filter((f) => f.check === 'layout');
    expect(costs.map((f) => f.cost)).toEqual([2, 1]);
    const next = apply(r, costs[0]!);
    expect(next.look).toBe('clean');
    expect(review(next).findings.filter((f) => f.check === 'layout')).toEqual([]);
  });
  it('finds private details at the top of the page', () => {
    const r = { ...sampleResume(), layout: page };
    const f = find(r, (x) => x.check === 'personal');
    expect(apply(r, f).dropped).toEqual(['Religion : Muslim']);
  });

  it('never takes a phone number out along with a birth date in the same row', () => {
    const line = 'Date of birth: 04/05/2003 Phone number: (+20) 1005550188';
    const r = { ...sampleResume(), layout: { ...page, header: [line] } };
    const f = find(r, (x) => x.check === 'personal');
    expect(f.how).toMatchObject({ kind: 'act', safe: false });
    const next = apply(r, f);
    expect(next.dropped).toEqual([]);
    expect(next.look).toBe('clean');
    expect(find(next, (x) => x.check === 'personal')).toBeUndefined();
  });
});

describe('reading dates', () => {
  it('knows the ways CVs write them', () => {
    expect(readDate('Jun 2026')).toMatchObject({ year: 2026, month: 5, style: 'month' });
    expect(readDate('September, 2025')).toMatchObject({ year: 2025, month: 8 });
    expect(readDate('06/2026')).toMatchObject({ month: 5, style: 'digits' });
    expect(readDate('2027 (Expected)')).toMatchObject({ year: 2027, month: null, after: ' (Expected)' });
    expect(readDate('Summer 2026')).toBeNull();
  });
});

describe('a CV that says nothing about what was done', () => {
  const bare = () => ({
    ...sampleResume(),
    experience: [],
    projects: [],
    summary: '',
    order: ['education', 'courses', 'skills'],
    extra: [
      {
        id: 'courses',
        heading: 'Training Courses',
        text: '• Summer training at Nile Motors factory (August 2025)\n• SolidWorks course',
      },
    ],
  });

  it('asks once, starting from what the CV already names', () => {
    const f = review(bare()).findings.filter((x) => x.target.at === 'addEntry');
    expect(f).toHaveLength(1);
    expect(f[0]?.reasons.length).toBeGreaterThan(3);
    expect(f[0]?.how).toMatchObject({
      kind: 'entry',
      start: { title: 'Summer training', place: 'Nile Motors factory', end: 'August 2025' },
    });
  });

  it('turns the answers into a job, and the score follows', () => {
    const r = bare();
    const f = find(r, (x) => x.target.at === 'addEntry');
    const next = apply(
      r,
      f,
      JSON.stringify({
        kind: 'work',
        title: 'Summer Trainee',
        place: 'Nile Motors',
        start: 'Jul 2025',
        end: 'Aug 2025',
        lines: '- Checked 40 machines a week with the maintenance team\nReplaced worn belts on 6 lines',
      }),
    );
    expect(next.experience[0]).toMatchObject({
      role: 'Summer Trainee',
      company: 'Nile Motors',
      bullets: ['Checked 40 machines a week with the maintenance team', 'Replaced worn belts on 6 lines'],
    });
    // It comes after the education, not at the end of the page.
    expect(next.order.indexOf('experience')).toBe(next.order.indexOf('education') + 1);
    expect(next.order.indexOf('courses')).toBeGreaterThan(next.order.indexOf('experience'));
    expect(review(next).score).toBeGreaterThan(review(r).score + 30);
  });
});

describe('a CV typed in capitals', () => {
  it('is set in normal letters in one press, with names and short forms kept', () => {
    const r = sampleResume();
    r.summary = '';
    r.experience = r.experience.slice(0, 1).map((e) => ({
      ...e,
      role: 'IT SUPPORT INTERN',
      company: 'BANK OF THE NILE',
      bullets: ['BUILT A WEBSITE USING PHP AND MYSQL. TESTED THE HTTP SERVER WITH THE HR TEAM.'],
    }));
    r.projects = [];
    const f = find(r, (x) => x.target.at === 'capitals');
    const next = apply(r, f);
    expect(next.experience[0]).toMatchObject({
      role: 'IT Support Intern',
      company: 'Bank of the Nile',
      bullets: ['Built a website using PHP and MySQL. Tested the HTTP server with the HR team.'],
    });
    // Lines already typed normally stay as they are.
    expect(next.education).toEqual(r.education);
    expect(review(next).findings.some((x) => x.target.at === 'capitals')).toBe(false);
  });
});

describe('a CV without section headings', () => {
  it('costs points until it is set on a page that has them', () => {
    const r = {
      ...sampleResume(),
      layout: {
        columns: false,
        picture: false,
        panels: false,
        untitled: true,
        smallest: 10,
        pages: 1,
        header: [],
      },
    };
    const f = find(r, (x) => x.check === 'layout');
    expect(f.cost).toBe(3);
    expect(review(apply(r, f)).findings.some((x) => x.check === 'layout')).toBe(false);
  });
});
