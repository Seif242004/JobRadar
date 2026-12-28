import { describe, expect, it } from 'vitest';
import { emptyResume, filled, resumeToText, type Resume } from './model';
import { cleanTitle, pageLines, planRequestOf, rankVersions, skillsFor, tailorResume } from './tailor';

// Invented people and jobs: real-looking, but nobody's actual CV.
function backendCv(): Resume {
  return {
    ...emptyResume(),
    name: 'Lina Haddad',
    email: 'lina.haddad@example.com',
    phone: '+20 000 000 0000',
    location: 'Cairo, Egypt',
    links: [
      { label: 'linkedin.com/in/lina-haddad', url: 'https://linkedin.com/in/lina-haddad' },
      { label: 'github.com/linahaddad', url: 'https://github.com/linahaddad' },
    ],
    summary:
      'Computer engineering student who builds reliable backend services. Shipped payment APIs used by thousands of customers.',
    education: [
      {
        id: 'edu-1',
        school: 'Nile Institute of Technology',
        location: 'Cairo, Egypt',
        degree: 'B.Sc. Computer Engineering',
        start: 'Sep 2021',
        end: 'Jul 2026',
        details: 'GPA 3.6',
      },
    ],
    experience: [
      {
        id: 'exp-1',
        role: 'Software Engineering Intern',
        company: 'Delta Pay',
        team: 'Wallet Team',
        location: 'Cairo, Egypt',
        start: 'Jun 2025',
        end: 'Sep 2025',
        bullets: [
          'Built 12 REST endpoints for the wallet service in Java and Spring Boot, cutting checkout errors by 18%',
          'Wrote integration tests with JUnit and Testcontainers for the ledger module',
          'Organised the weekly demo for the team and kept its notes',
        ],
      },
      {
        id: 'exp-2',
        role: 'Teaching Assistant',
        company: 'Nile Institute of Technology',
        team: '',
        location: 'Cairo, Egypt',
        start: 'Feb 2024',
        end: 'Jun 2024',
        bullets: ['Ran weekly labs on data structures for 60 students'],
      },
    ],
    projects: [
      {
        id: 'prj-1',
        name: 'TrainSeat',
        tech: 'Java, Spring Boot, PostgreSQL',
        kind: 'Personal Project',
        start: '2025',
        end: '',
        link: 'https://github.com/linahaddad/trainseat',
        bullets: ['Seat booking API with optimistic locking that handles 500 bookings a minute'],
      },
    ],
    skills: [
      { id: 'skl-1', label: 'Languages', items: 'Python, C++, Java, SQL' },
      { id: 'skl-2', label: 'Tools', items: 'Figma, Git, Docker' },
      { id: 'skl-3', label: 'Frameworks', items: 'React, Spring Boot, FastAPI' },
    ],
    headings: { experience: 'Work Experience' },
    order: ['summary', 'education', 'experience', 'projects', 'skills'],
    origin: 'pdf',
  };
}

/** The long version with everything: more bullets and skills than fit on one page. */
function mainCv(): Resume {
  const b = backendCv();
  return {
    ...b,
    experience: [
      {
        ...b.experience[0]!,
        bullets: [
          ...b.experience[0]!.bullets,
          'Moved wallet events to Kafka with idempotent consumers, removing duplicate payouts',
          'Designed microservices for refunds with Spring Boot and PostgreSQL behind an API gateway',
        ],
      },
      b.experience[1]!,
    ],
    skills: [
      { id: 'skl-1', label: 'Languages', items: 'Python, C++, Java, SQL, Go' },
      { id: 'skl-2', label: 'Tools', items: 'Figma, Git, Docker, Kafka, Kubernetes' },
      { id: 'skl-3', label: 'Frameworks', items: 'React, Spring Boot, FastAPI' },
    ],
  };
}

const job = {
  title: 'Backend Engineer Intern (m/f/d) - Cairo',
  company: 'Orbit Logistics',
  text: `We are hiring a backend intern to build microservices in Java and Spring Boot.
You will work with Kafka, PostgreSQL and Docker, write REST APIs and tests, and deploy with Kubernetes.
Nice to have: Kotlin. Our microservices handle shipments across Egypt.`,
};

describe('light tailoring', () => {
  it('keeps the CV itself: entries, dates, links, headings and order are untouched', () => {
    const base = backendCv();
    const { resume } = tailorResume(base, mainCv(), job);
    expect(resume.name).toBe(base.name);
    expect(resume.links).toEqual(base.links);
    expect(resume.education).toEqual(base.education);
    expect(resume.headings).toEqual(base.headings);
    expect(resume.order).toEqual(base.order);
    expect(resume.experience.map((e) => [e.role, e.company, e.team, e.start, e.end])).toEqual(
      base.experience.map((e) => [e.role, e.company, e.team, e.start, e.end]),
    );
    expect(resume.experience.map((e) => e.bullets.length)).toEqual(
      base.experience.map((e) => e.bullets.length),
    );
    expect(resume.projects).toEqual(base.projects);
  });

  it('stays about the same length, so a one-page CV stays one page', () => {
    const base = backendCv();
    const { resume } = tailorResume(base, mainCv(), job);
    expect(pageLines(resume)).toBeLessThanOrEqual(pageLines(base));
  });

  it("never leaves a line's closing full stop in the middle of the reordered list", () => {
    const base = backendCv();
    base.skills = [{ id: 'skl-2', label: 'Tools', items: 'Figma, Git, Docker.' }];
    const { resume } = tailorResume(base, null, job);
    const tools = resume.skills[0]!.items;
    expect(tools.startsWith('Docker, ')).toBe(true);
    expect(tools).not.toContain('.');
  });

  it('keeps what stands in brackets with its skill', () => {
    const base = backendCv();
    base.skills = [
      { id: 'skl-2', label: 'Tools', items: 'Excel (Power Query, pivot tables), Figma, Docker' },
    ];
    const { resume } = tailorResume(base, null, job);
    expect(resume.skills[0]!.items).toBe('Docker, Excel (Power Query, pivot tables), Figma');
  });

  it('puts the skills the job asks for first, and the lines with them higher', () => {
    const { resume } = tailorResume(backendCv(), mainCv(), job);
    const languages = resume.skills.find((s) => s.label === 'Languages')!;
    expect(languages.items.startsWith('Java, ')).toBe(true);
    expect(resume.skills.find((s) => s.label === 'Frameworks')!.items.startsWith('Spring Boot')).toBe(true);
    // Every skill is still there, only the order changed.
    expect(languages.items.split(', ').sort()).toEqual('Python, C++, Java, SQL'.split(', ').sort());
  });

  it('aims the summary at the role, replacing an old objective instead of adding a second', () => {
    const base = { ...backendCv(), summary: 'Backend-minded student. Seeking a frontend internship.' };
    const { resume } = tailorResume(base, null, job);
    expect(resume.summary).toBe(
      'Backend-minded student. Seeking the Backend Engineer Intern role at Orbit Logistics.',
    );
  });

  it('swaps a weak bullet for a stronger one about the same job from Main, never inventing one', () => {
    const base = backendCv();
    const main = mainCv();
    const { resume, changes } = tailorResume(base, main, job);
    const intern = resume.experience[0]!;
    expect(intern.bullets).not.toContain('Organised the weekly demo for the team and kept its notes');
    expect(changes.some((c) => c.kind === 'bullet' && c.where === 'Software Engineering Intern')).toBe(true);
    // Every bullet comes from one of the person's own CVs.
    const known = new Set([...base.experience, ...main.experience].flatMap((e) => filled(e.bullets)));
    for (const e of resume.experience) for (const b of filled(e.bullets)) expect(known.has(b)).toBe(true);
    // The teaching job has no twin with other bullets, so it is left as it was.
    expect(resume.experience[1]).toEqual(base.experience[1]);
  });

  it('adds a skill the job asks for only when Main lists it, and lists the rest as missing', () => {
    const { resume, missing } = tailorResume(backendCv(), mainCv(), job);
    expect(resume.skills.find((s) => s.label === 'Tools')!.items).toMatch(/Kafka|Kubernetes/);
    expect(missing).toContain('kotlin');
    expect(resumeToText(resume).toLowerCase()).not.toContain('kotlin');
  });

  it('changes nothing but the summary for a job the CV has nothing to do with', () => {
    const base = backendCv();
    const { changes } = tailorResume(base, mainCv(), {
      title: 'Pastry Chef',
      company: 'Sweet Corner',
      text: 'Bake croissants and cakes every morning. Pastry experience with laminated dough and sugar work.',
    });
    expect(changes.map((c) => c.kind)).toEqual(['summary']);
  });

  it('raises keyword coverage', () => {
    const r = tailorResume(backendCv(), mainCv(), job);
    expect(r.coverageAfter).toBeGreaterThanOrEqual(r.coverageBefore);
  });
});

describe('with an AI plan', () => {
  it('sends only the CV being tailored, with every bullet under a key the plan refers back to', () => {
    const body = planRequestOf(backendCv(), job);
    expect(body.cv.skills[0]).toEqual({ label: 'Languages', items: ['Python', 'C++', 'Java', 'SQL'] });
    expect(body.cv.entries.map((e) => e.key)).toEqual(['exp:exp-1', 'exp:exp-2', 'proj:prj-1']);
    expect(body.cv.entries[0]?.heading).toBe('Software Engineering Intern, Delta Pay');
    expect(body.job.title).toBe(job.title);
  });

  it('applies the order and checked summary, and keeps every word from the CV', () => {
    const base = backendCv();
    const plan = {
      skills: [
        { label: 'Frameworks', items: ['Spring Boot', 'React', 'FastAPI'] },
        { label: 'Languages', items: ['Java', 'SQL', 'Python', 'C++'] },
        { label: 'Tools', items: ['Docker', 'Git', 'Figma'] },
      ],
      entries: [{ key: 'exp:exp-1', order: [1, 0, 2] }],
      summary: 'Computer engineering student who builds reliable backend services in Java and Spring Boot.',
      model: 'nvidia/nemotron',
      notes: [],
    };
    const { resume, changes } = tailorResume(base, null, job, plan);
    expect(resume.skills.map((g) => g.label)).toEqual(['Frameworks', 'Languages', 'Tools']);
    expect(resume.skills[1]?.items).toBe('Java, SQL, Python, C++');
    expect(resume.experience[0]?.bullets[0]).toBe(base.experience[0]?.bullets[1]);
    expect(resume.summary).toBe(plan.summary);
    expect(changes.map((c) => c.kind)).toEqual(expect.arrayContaining(['skills', 'order', 'summary']));
  });

  it('ignores a planned line whose items are not exactly the CV’s, and a bad bullet order', () => {
    const base = backendCv();
    const plan = {
      skills: [{ label: 'Languages', items: ['Java', 'Kotlin'] }],
      entries: [{ key: 'exp:exp-1', order: [0, 0, 1] }],
      summary: null,
      notes: [],
    };
    const { resume } = tailorResume(base, null, job, plan);
    expect(resume.skills.map((g) => g.items)).toEqual(base.skills.map((g) => g.items));
    expect(resume.experience[0]?.bullets).toEqual(base.experience[0]?.bullets);
    expect(resumeToText(resume)).not.toContain('Kotlin');
  });
});

describe('picking the version', () => {
  it('takes the one-page version that already fits the job best and skips Main', () => {
    const ai: Resume = {
      ...emptyResume(),
      name: 'Lina Haddad',
      summary: 'Machine learning student working on NLP and computer vision with PyTorch.',
      skills: [{ id: 's', label: 'ML', items: 'PyTorch, TensorFlow, scikit-learn, NLP' }],
    };
    const ranked = rankVersions(
      [
        { id: 'ai', kind: 'page', resume: ai },
        { id: 'be', kind: 'page', resume: backendCv() },
        { id: 'main', kind: 'main', resume: mainCv() },
      ],
      job,
    );
    expect(ranked.map((r) => r.version.id)).toEqual(['be', 'ai']);
  });
});

describe('job titles', () => {
  it('drops gender tags and the city after a dash', () => {
    expect(cleanTitle('Backend Engineer Intern (m/f/d) - Cairo')).toBe('Backend Engineer Intern');
    expect(cleanTitle('Werkstudent Software (all genders)')).toBe('Werkstudent Software');
  });
});

describe('skillsFor', () => {
  it('splits the skills a job names into ones the CV shows and ones it does not', () => {
    const { have, missing } = skillsFor(backendCv(), job);
    expect(have).toContain('java');
    expect(missing).toContain('kotlin');
    expect(have).not.toContain('kotlin');
  });
});
