import { describe, expect, it } from 'vitest';
import { resumeToText, type Resume } from './model';
import { parseResumeText, type ResumeLine } from './parse';
import { readDoc, type PdfDoc } from './pdfText';
import datesBeside from './__fixtures__/dates-beside.pdf?inline';
import denseA from './__fixtures__/dense-a.pdf?inline';
import denseB from './__fixtures__/dense-b.pdf?inline';
import drawn from './__fixtures__/drawn-bullets.pdf?inline';
import jake from './__fixtures__/jake-links.pdf?inline';
import namesBeside from './__fixtures__/names-beside.pdf?inline';
import sideColumn from './__fixtures__/side-column.pdf?inline';
import twoColumn from './__fixtures__/two-column.pdf?inline';
import word from './__fixtures__/word-export.pdf?inline';

const FILES: Record<string, string> = {
  'jake-links.pdf': jake,
  'word-export.pdf': word,
  'drawn-bullets.pdf': drawn,
  'two-column.pdf': twoColumn,
  'side-column.pdf': sideColumn,
  'names-beside.pdf': namesBeside,
  'dates-beside.pdf': datesBeside,
  'dense-a.pdf': denseA,
  'dense-b.pdf': denseB,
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
async function readLines(name: string): Promise<ResumeLine[]> {
  const pdfjs = await import('pdfjs-dist/legacy/build/pdf.mjs');
  const task = pdfjs.getDocument({ data: bytes(name), fontExtraProperties: true, verbosity: 0 });
  try {
    const doc: PdfDoc = await task.promise;
    return await readDoc(doc);
  } finally {
    void task.destroy();
  }
}

async function read(name: string): Promise<Resume> {
  return parseResumeText(await readLines(name));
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

  it('a coloured side column with its own line spacing, a name on two lines and spaced-out headings', async () => {
    const r = await read('side-column.pdf');
    expect(r).toMatchObject({
      name: 'Nadine Sherif',
      headline: 'MARKETING SPECIALIST',
      email: 'nadine.sherif@example.com',
      phone: '010 0555 0201',
      location: 'Nasr City, Cairo',
    });
    expect(r.summary).toMatch(/^Creative and hardworking .* reputable company\.$/);
    expect(r.experience.map((e) => [e.role, e.company, e.end, e.bullets.length])).toEqual([
      ['Social Media Intern', 'Delta Juice Co.', 'Sep 2025', 2],
      ['Event Volunteer', 'Nile Youth Forum', 'Mar 2024', 1],
    ]);
    expect(r.education[0]).toMatchObject({
      school: 'Delta University for Arts',
      degree: 'BA in Mass Communication',
      start: '2021',
    });
    // The dots that rate each skill are no text.
    expect(r.skills.map((s) => s.items)).toEqual([
      'Adobe Photoshop, Content Writing, Meta Business Suite, Excel',
    ]);
    expect(r.extra.map((x) => [x.heading, x.text])).toEqual([
      ['Languages', 'Arabic - Native\nEnglish - Fluent'],
    ]);
  });

  it('a table with the section names in its first column', async () => {
    const r = await read('names-beside.pdf');
    expect(r).toMatchObject({ name: 'Mai Khaled', phone: '0100 555 0166' });
    expect(r.summary).toBe('Seeking a position in human resources.');
    expect(r.education[0]).toMatchObject({
      school: 'Nile Delta Business School',
      degree: 'BSc Business Administration, HR major',
      end: 'May 2025',
    });
    expect(r.experience.map((e) => [e.role, e.company, e.bullets.length])).toEqual([
      ['HR Intern', 'Amber Hotels', 2],
      ['Sales Associate', 'Cotton Shop', 1],
    ]);
    expect(r.skills[0]?.items).toBe('MS Office, Google Sheets, Odoo HR');
  });

  it('dates and levels in a column of their own, read across', async () => {
    const r = await read('dates-beside.pdf');
    expect(r).toMatchObject({ name: 'Salma Fathy', phone: '+20 106 555 0188', location: 'Tanta, Egypt' });
    expect(r.education[0]).toMatchObject({
      school: 'Tanta Business College',
      degree: 'BCom Accounting',
      start: '2020',
      end: '2024',
      details: 'GPA 3.4',
    });
    expect(
      r.experience.map((e) => [e.role, e.company, e.location, e.start, e.end, e.bullets.length]),
    ).toEqual([
      ['Accountant', 'Gharbia Mills', 'Tanta', '01/2025', 'Present', 3],
      ['Audit Intern', 'Nile Audit', 'Cairo', '07/2023', '08/2023', 1],
    ]);
    expect(r.skills.map((s) => [s.label, s.items])).toEqual([
      ['Advanced', 'Excel, SAP'],
      ['Basic', 'Power BI, SQL'],
    ]);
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

describe('dense CVs read back word for word', () => {
  it('keeps the summary, every section, teams, project types and the real link addresses', async () => {
    const r = await read('dense-a.pdf');
    expect(r.name).toBe('Layla Mansour');
    expect(r.location).toBe('Alexandria, Egypt');
    expect(r.links).toEqual([
      // The visible text is short; the address is the one in the PDF's link.
      { label: 'linkedin.com/in/layla-mansour', url: 'https://www.linkedin.com/in/layla-mansour-5a7b9c11/' },
      { label: 'github.com/laylam', url: 'https://github.com/laylam' },
    ]);
    expect(r.headings).toEqual({ summary: 'Professional Summary' });
    expect(r.summary).toBe(
      'Final-year Computer and Systems Engineering student focused on cloud infrastructure and data pipelines, with hands-on work in automation and observability. Shipped 9 projects alone and in teams, and currently a Cloud Engineering Intern at Orbit Telecom after internships at Pharos Health and Delta Logistics.',
    );
    expect(r.order.slice(0, 5)).toEqual(['summary', 'education', 'experience', 'projects', 'skills']);

    expect(r.education.map((e) => [e.degree, e.school, e.start, e.end])).toEqual([
      ['B.Sc. Computer and Systems Engineering', 'Alexandria University', '2021', '2026 (Expected)'],
      ['American Diploma', 'Nile Valley School', '', 'Graduated 2021'],
    ]);

    expect(r.experience.map((e) => [e.role, e.company, e.team, e.start, e.end, e.bullets.length])).toEqual([
      ['Cloud Engineering Intern', 'Orbit Telecom', 'Network Automation Team', 'Jun 2025', 'Present', 2],
      ['Data Engineering Intern', 'Pharos Health', 'Analytics Platform', 'Jan 2025', 'Feb 2025', 1],
      ['Software Intern', 'Delta Logistics', '', 'Jul 2024', 'Aug 2024', 1],
    ]);
    expect(r.experience[0]?.bullets[0]).toBe(
      'Automated provisioning for 120 virtual routers with Terraform and Ansible, cutting setup from two days to forty minutes per site.',
    );

    expect(r.projects).toHaveLength(2);
    expect(r.projects.map((p) => [p.name, p.tech, p.kind, p.start, p.end, p.link])).toEqual([
      [
        'TideWatch — Coastal Sensor Dashboard',
        'Go, MQTT, TimescaleDB, React',
        'Personal Project, Live',
        '',
        '',
        'https://tidewatch.example.dev/#/map',
      ],
      [
        'Clinic Queue System',
        'MERN Stack · MongoDB, Express, React, Node.js · Scrum',
        'Academic Project',
        '',
        '',
        '',
      ],
    ]);
    expect(r.projects[1]?.bullets).toEqual([
      'Built a booking and queue platform for a campus clinic serving 800 students across 4 roles (Students, Nurses, Doctors, Admins), with SMS reminders.',
    ]);

    expect(r.skills.map((g) => [g.label, g.items])).toEqual([
      ['Languages', 'Python, Go, Java, SQL, TypeScript'],
      [
        'Cloud / DevOps',
        'AWS (EC2, S3, Lambda), Terraform, Ansible, Docker, Kubernetes, Prometheus, Grafana, GitHub Actions, Linux',
      ],
      ['Data', 'PostgreSQL, dbt, Airflow, pandas, Spark'],
    ]);
    expect(r.extra.map((x) => [x.heading, x.text])).toEqual([
      ['Languages', 'Arabic (Native)\tEnglish (Fluent)\tSpanish (Basic)'],
    ]);
  });

  it('finds a projects section under its own name and a team written after the company', async () => {
    const r = await read('dense-b.pdf');
    expect(r.headings).toEqual({ summary: 'Professional Summary', projects: 'Data & Cloud Projects' });
    expect(r.order.slice(0, 5)).toEqual(['summary', 'education', 'projects', 'experience', 'skills']);
    // Nothing from the projects is filed under education.
    expect(r.education).toHaveLength(2);
    expect(r.projects.map((p) => p.name)).toEqual([
      'TideWatch — Coastal Sensor Dashboard',
      'Clinic Queue System',
      'Demand Forecasting Pipeline',
    ]);
    expect(r.projects.map((p) => p.kind)).toEqual([
      'Personal Project, Live',
      'Academic Project',
      'Academic Project',
    ]);
    expect(r.experience.map((e) => [e.company, e.team])).toEqual([
      ['Orbit Telecom', 'Network Automation Team'],
      ['Pharos Health', 'Analytics Platform'],
      ['Delta Logistics', ''],
    ]);
    expect(r.extra).toHaveLength(1);
  });

  it('loses no word of the page', async () => {
    for (const name of ['dense-a.pdf', 'dense-b.pdf']) {
      const r = await read(name);
      const words = (s: string) => s.toLowerCase().match(/[\p{L}\p{N}&+#%./-]+/gu) ?? [];
      const got = new Set(words(resumeToText(r)));
      const lines = await readLines(name);
      const missing = lines.flatMap((l) => words(l.text)).filter((w) => !got.has(w) && w !== '–');
      expect(missing, name).toEqual([]);
    }
  });
});
