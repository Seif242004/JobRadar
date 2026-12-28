/**
 * Four invented people, one for each field the app knows, with invented CVs, employers and jobs. They sign up
 * on the throwaway server the pictures are taken from (see README.md); nothing here is a real person's.
 */
export const API = process.env.SERVER_API ?? 'http://localhost:8080/api';
export const PASSWORD = 'Invented-Pass-123';
const run = Date.now().toString(36);

export type Field = 'TECH' | 'FINANCE' | 'BUSINESS' | 'MECHATRONICS';
export interface Person {
  field: Field;
  name: string;
  email: string;
  cv: string;
  roles: string[];
  lines: string[];
  jobs: Job[];
}
interface Job {
  title: string;
  company: string;
  about: string;
  asks: string[];
  mail?: string;
}

const cv = (name: string, headline: string, contact: string, parts: string) =>
  `${name}\n${headline}\n${contact}\n\n${parts.trim()}\n`;

export const PEOPLE: Person[] = [
  {
    field: 'TECH',
    name: 'Nour Hadidi',
    email: `nour-${run}@example.com`,
    roles: ['Backend Developer', 'Software Engineer'],
    lines: [
      'Built the booking API of a clinic in Java and Spring Boot, used by 9 branches every day.',
      'Moved a reports page from 6 seconds to under 1 second with two PostgreSQL indexes.',
      'Wrote integration tests for payments, which caught 14 faults before a release.',
      'Packed a course project in Docker so that a new teammate starts it with one command.',
      'Made a bus-times app in React and TypeScript that 300 students of one campus use.',
    ],
    cv: cv(
      'Nour Hadidi',
      'Junior Backend Developer',
      'nour.hadidi@example.com | +20 100 000 0001 | Cairo, Egypt',
      `
EXPERIENCE
Backend Intern, Lotus Clinics, Jun 2026 - Sep 2026
- Built the booking API of a clinic in Java and Spring Boot, used by 9 branches every day.
- Moved a reports page from 6 seconds to under 1 second with two PostgreSQL indexes.
- Wrote integration tests for payments, which caught 14 faults before a release.

PROJECTS
Campus Bus Times, Feb 2026 - May 2026
- Made a bus-times app in React and TypeScript that 300 students of one campus use.
- Packed a course project in Docker so that a new teammate starts it with one command.

EDUCATION
BSc Computer Science, Palm Hill University, 2022 - 2026

SKILLS
Languages: Java, TypeScript, SQL, Python
Tools: Spring Boot, PostgreSQL, Docker, Git, React
`,
    ),
    jobs: [
      {
        title: 'Junior Backend Developer',
        company: 'Papyrus Pay',
        about: 'We build payment tools for small shops in Egypt.',
        asks: [
          'Java and Spring Boot',
          'PostgreSQL or another SQL database',
          'Docker and Git',
          'Kafka is a plus',
        ],
      },
      {
        title: 'Java Developer (Graduate Program)',
        company: 'Delta Freight',
        about: 'Our team plans 4,000 deliveries a day.',
        asks: ['Java', 'REST APIs', 'Unit testing', 'Clear English'],
      },
      {
        title: 'Full Stack Engineer',
        company: 'Sakia Learning',
        about: 'An online school for 60,000 pupils.',
        asks: ['React and TypeScript', 'Java or Node.js', 'SQL', 'CI/CD'],
        mail: 'jobs@sakia-learning.example',
      },
      {
        title: 'Software Engineering Intern',
        company: 'Horus Maps',
        about: 'We draw maps for delivery drivers.',
        asks: ['Any programming language', 'Data structures', 'Git'],
      },
      {
        title: 'Platform Engineer',
        company: 'Blue Nile Cloud',
        about: 'We run servers for banks.',
        asks: ['Kubernetes', 'Terraform', 'Linux', 'Go or Python'],
      },
      {
        title: 'QA Automation Engineer',
        company: 'Fanous Games',
        about: 'Mobile games made in Alexandria.',
        asks: ['Selenium or Appium', 'Java', 'Test plans'],
      },
      {
        title: 'Data Engineer, Early Career',
        company: 'Reed Analytics',
        about: 'We count what shops sell.',
        asks: ['Python', 'SQL', 'Airflow', 'Spark is a plus'],
      },
      {
        title: 'Senior Technical Customer Integrations and Developer Experience Engineer',
        company: 'International Company for Integrated Payment Systems',
        about: 'Long names happen.',
        asks: ['Java', 'APIs'],
      },
      {
        title: 'Backend Trainee',
        company: 'Mint Kitchen',
        about: 'Food orders for offices.',
        asks: ['Java', 'SQL', 'Willing to learn'],
        mail: 'hr@mint-kitchen.example',
      },
    ],
  },
  {
    field: 'FINANCE',
    name: 'Salma Wahdan',
    email: `salma-${run}@example.com`,
    roles: ['Junior Accountant', 'Financial Analyst'],
    lines: [
      'Closed the monthly books of 3 shops with a senior accountant, two days earlier than before.',
      'Matched 1,200 bank lines a month against invoices in Excel and Odoo.',
      'Prepared VAT returns for 11 small clients under review.',
      'Built a cash-flow sheet that showed late payers, cutting overdue invoices by a fifth.',
      'Won second place in a valuation contest between 24 university teams.',
    ],
    cv: cv(
      'Salma Wahdan',
      'Accounting Graduate',
      'salma.wahdan@example.com | +20 100 000 0002 | Giza, Egypt',
      `
EXPERIENCE
Accounting Trainee, Nakhil Audit Office, Jan 2026 - Jun 2026
- Closed the monthly books of 3 shops with a senior accountant, two days earlier than before.
- Matched 1,200 bank lines a month against invoices in Excel and Odoo.
- Prepared VAT returns for 11 small clients under review.

PROJECTS
Cash-flow Sheet, Mar 2025 - May 2025
- Built a cash-flow sheet that showed late payers, cutting overdue invoices by a fifth.

EDUCATION
Bachelor of Commerce, Accounting, Palm Hill University, 2021 - 2025

SKILLS
Accounting: IFRS, VAT, Bank reconciliation, Budgeting
Tools: Excel, Odoo, Power BI
`,
    ),
    jobs: [
      {
        title: 'Junior Accountant',
        company: 'Rimal Foods',
        about: 'A family food company in 6th of October City.',
        asks: ['Bank reconciliation', 'Excel', 'VAT', 'SAP is a plus'],
      },
      {
        title: 'Financial Analyst Trainee',
        company: 'Sidra Capital',
        about: 'We study small companies for investors.',
        asks: ['Financial modeling', 'Excel', 'IFRS'],
      },
      {
        title: 'Accounts Payable Officer',
        company: 'Karnak Hotels',
        about: 'Five hotels on the Red Sea.',
        asks: ['Invoices', 'Odoo or SAP', 'Attention to detail'],
        mail: 'careers@karnak-hotels.example',
      },
    ],
  },
  {
    field: 'BUSINESS',
    name: 'Omar Bakri',
    email: `omar-${run}@example.com`,
    roles: ['Marketing Specialist', 'Operations Coordinator'],
    lines: [
      'Ran the social pages of a bookshop and grew them from 2,000 to 9,500 followers in a year.',
      'Planned a student fair with 40 employers and 1,500 visitors.',
      'Wrote a weekly newsletter that 38 of every 100 readers open.',
      'Cut late deliveries of a small shop by a third with a simple tracking sheet.',
      'Interviewed 60 customers and turned what they said into 5 changes to the menu.',
    ],
    cv: cv(
      'Omar Bakri',
      'Marketing and Operations Graduate',
      'omar.bakri@example.com | +20 100 000 0003 | Alexandria, Egypt',
      `
EXPERIENCE
Marketing Assistant, Corner Bookshop, Sep 2024 - Aug 2025
- Ran the social pages of a bookshop and grew them from 2,000 to 9,500 followers in a year.
- Wrote a weekly newsletter that 38 of every 100 readers open.
- Cut late deliveries of a small shop by a third with a simple tracking sheet.

VOLUNTEERING
Events Lead, Student Union, Oct 2023 - May 2024
- Planned a student fair with 40 employers and 1,500 visitors.

EDUCATION
BA Business Administration, Marketing, Palm Hill University, 2020 - 2024

SKILLS
Marketing: Social media, Copywriting, Google Analytics, Canva
Office: Excel, PowerPoint, Customer interviews
`,
    ),
    jobs: [
      {
        title: 'Marketing Coordinator',
        company: 'Yasmin Home',
        about: 'Furniture made in Damietta.',
        asks: ['Social media', 'Copywriting', 'Google Analytics', 'Arabic and English'],
      },
      {
        title: 'Operations Associate',
        company: 'Wasla Delivery',
        about: 'Same-day delivery in Cairo.',
        asks: ['Excel', 'Customer service', 'Reporting'],
      },
      {
        title: 'HR Assistant',
        company: 'Qasr Textiles',
        about: 'A cotton mill with 700 people.',
        asks: ['Recruitment', 'Excel', 'Communication'],
        mail: 'people@qasr-textiles.example',
      },
    ],
  },
  {
    field: 'MECHATRONICS',
    name: 'Hana Fikry',
    email: `hana-${run}@example.com`,
    roles: ['Automation Engineer', 'Mechatronics Engineer'],
    lines: [
      'Programmed a Siemens PLC that sorts bottles by height, 45 a minute.',
      'Designed the gripper of a robot arm in SolidWorks and printed it for a tenth of the price.',
      'Wired and tested a control panel for a water pump under an electrical engineer.',
      'Wrote the STM32 code of a line-following robot that came third of 18 teams.',
      'Drew a maintenance plan that cut the stops of one machine from 6 to 2 a month.',
    ],
    cv: cv(
      'Hana Fikry',
      'Mechatronics Engineering Graduate',
      'hana.fikry@example.com | +20 100 000 0004 | 10th of Ramadan City, Egypt',
      `
EXPERIENCE
Maintenance Trainee, Ward Plastics, Jul 2025 - Sep 2025
- Drew a maintenance plan that cut the stops of one machine from 6 to 2 a month.
- Wired and tested a control panel for a water pump under an electrical engineer.

PROJECTS
Bottle Sorter, Oct 2025 - Jun 2026
- Programmed a Siemens PLC that sorts bottles by height, 45 a minute.
- Designed the gripper of a robot arm in SolidWorks and printed it for a tenth of the price.

EDUCATION
BSc Mechatronics Engineering, Palm Hill University, 2021 - 2026

SKILLS
Automation: Siemens TIA Portal, PLC, HMI, Sensors
Design: SolidWorks, AutoCAD, C, STM32
`,
    ),
    jobs: [
      {
        title: 'Automation Engineer',
        company: 'Shams Glass',
        about: 'Glass bottles for the food industry.',
        asks: ['PLC programming, Siemens TIA Portal', 'HMI', 'Sensors', 'AutoCAD'],
      },
      {
        title: 'Maintenance Engineer',
        company: 'Zahra Cement',
        about: 'Two production lines near Suez.',
        asks: ['Preventive maintenance', 'Hydraulics', 'PLC'],
      },
      {
        title: 'Mechatronics Intern',
        company: 'Tuk Motion',
        about: 'Electric three-wheelers.',
        asks: ['SolidWorks', 'Embedded C', 'Curiosity'],
        mail: 'work@tuk-motion.example',
      },
    ],
  },
];

type Json = Record<string, unknown>;
async function call<T = Json>(
  token: string | null,
  method: string,
  path: string,
  body?: unknown,
): Promise<T> {
  for (let tries = 0; ; tries++) {
    const res = await fetch(`${API}${path}`, {
      method,
      headers: {
        'Content-Type': 'application/json',
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
      },
      ...(body === undefined ? {} : { body: JSON.stringify(body) }),
    });
    if (res.status === 429 && tries < 20) {
      await new Promise((r) => setTimeout(r, 2000));
      continue;
    }
    const text = await res.text();
    if (!res.ok) throw new Error(`${method} ${path} answered ${String(res.status)}: ${text}`);
    return (text ? JSON.parse(text) : undefined) as T;
  }
}

const textOf = (j: Job) => `${j.about} We are hiring a ${j.title} in Cairo, Egypt. Hybrid, full time.

What you will do
- Work with a small team on things customers use every day
- Take part in planning and say what you think
- Keep your work tested and written down

What we ask for
${j.asks.map((a) => `- ${a}`).join('\n')}

What you get
- A mentor for the first six months
- Two days a week from home
- Private health insurance
${j.mail ? `\nSend your CV to ${j.mail}.` : ''}`;

/** The account the throwaway server makes for itself (JOBRADAR_ADMIN_EMAIL in phone.yml). */
export const ADMIN = 'admin@example.com';

export const tokensOf = (email: string) =>
  call<Seeded['tokens']>(null, 'POST', '/auth/login', { email, password: PASSWORD });

export interface Seeded {
  person: Person;
  tokens: { accessToken: string; refreshToken: string };
  jobs: { id: string; title: string }[];
}

/** The server says 409 to what it already has, which is as good. */
const unlessThere = (e: unknown) => {
  if (!String(e).includes('answered 409')) throw e;
};

/** Fills in what setting up asks for. */
export async function setUp(person: Person, tokens: Seeded['tokens']) {
  const as = <T = Json>(method: string, path: string, body?: unknown) =>
    call<T>(tokens.accessToken, method, path, body);
  const me = '/profile/me';
  await as('PATCH', `${me}/preferences`, {
    fields: [person.field],
    roles: person.roles,
    levels: ['INTERN', 'JUNIOR'],
    cities: ['Cairo'],
    remote: ['REMOTE', 'HYBRID', 'ONSITE'],
    jobTypes: ['FULL_TIME', 'INTERNSHIP'],
  });
  const profile = await as<{ header: Json }>('GET', me);
  await as('PUT', `${me}/header`, {
    ...profile.header,
    fullName: person.name,
    email: person.email,
    location: 'Cairo, Egypt',
  });
  await as('POST', `${me}/bullets/batch`, {
    bullets: person.lines.map((text) => ({ section: 'EXPERIENCE', group: 'My work', text })),
  });
  await as('POST', `${me}/tracks`, {
    name: person.roles[0],
    roles: person.roles,
    keywords: [],
    active: true,
  }).catch(unlessThere);
  await as('POST', `${me}/onboarding/complete`);
}

/** Signs the person up the way the site does, adds the jobs, and waits until they are scored. */
export async function settle(person: Person, everyJob: Job[]): Promise<Seeded> {
  const tokens = await call<Seeded['tokens']>(null, 'POST', '/auth/register', {
    email: person.email,
    password: PASSWORD,
    displayName: person.name,
    inviteCode: 'test-only',
  });
  const as = <T = Json>(method: string, path: string, body?: unknown) =>
    call<T>(tokens.accessToken, method, path, body);
  await setUp(person, tokens);
  const jobs: Seeded['jobs'] = [];
  for (const j of everyJob) {
    const site = j.mail ? {} : { applyUrl: `https://jobs.example.com/${run}/${String(jobs.length)}` };
    jobs.push(
      await as<{ id: string; title: string }>('POST', '/postings/manual', {
        title: j.title,
        companyName: j.company,
        text: textOf(j),
        ...site,
      }),
    );
  }
  const mine = new Set(person.jobs.map((j) => j.title));
  for (let i = 0; i < 60; i++) {
    const page = await as<{ items: unknown[] }>('GET', '/matches?limit=50');
    if (page.items.length >= Math.min(mine.size, 3)) break;
    await new Promise((r) => setTimeout(r, 1000));
  }
  return { person, tokens, jobs };
}

/** Applications at every stage, as someone some weeks into looking has them. */
export async function applyAround({ tokens, jobs }: Seeded) {
  const as = <T = Json>(method: string, path: string, body?: unknown) =>
    call<T>(tokens.accessToken, method, path, body);
  const applied = async (i: number, stages: string[]) => {
    const job = jobs.at(i);
    if (!job) return;
    const { id } = await as<{ id: string }>('POST', '/applications/applied', { postingId: job.id });
    for (const status of stages) await as('POST', `/applications/${id}/status`, { status });
    return id;
  };
  const talk = await applied(3, ['REPLIED', 'INTERVIEW']);
  if (talk) {
    const at = new Date(Date.now() + 2 * 86_400_000);
    at.setHours(11, 0, 0, 0);
    await as('PUT', `/applications/${talk}/interview`, { at: at.toISOString() });
    await as('PUT', `/applications/${talk}/notes`, { notes: 'Ask who the mentor would be.' });
  }
  await applied(4, []);
  await applied(5, ['REJECTED']);
  for (const i of [0, 2, 6, 7]) {
    const job = jobs.at(i);
    // The server may have proposed a strong match on its own by now, which is as good.
    if (job) await as('POST', '/applications', { postingId: job.id }).catch(unlessThere);
  }
}
