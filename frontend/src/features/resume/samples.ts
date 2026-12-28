import type { CareerField } from '@/api/common';
import { emptyResume, newId, type Resume } from './model';

/** An address no real person has: LinkedIn names hold no dots. */
const profileOf = (name: string) => {
  const page = `linkedin.com/in/${name.toLowerCase().replace(' ', '.')}.example`;
  return { label: page, url: `https://${page}` };
};

/**
 * A sample in the shape of Jake Gutierrez's one-page resume template (MIT licensed): name and
 * contact line, then Education, Experience, Projects and Technical Skills. The person is made up.
 */
function techResume(): Resume {
  return {
    version: 1,
    name: 'Nour Hassan',
    headline: '',
    email: 'nour.hassan@example.com',
    phone: '+20 000 000 0000',
    location: 'Cairo, Egypt',
    links: [profileOf('Nour Hassan')],
    summary: '',
    education: [
      {
        id: newId('edu'),
        school: 'German University in Cairo',
        location: 'Cairo, Egypt',
        degree: 'Bachelor of Science in Computer Engineering, GPA 1.4 (German scale)',
        start: 'Sep 2022',
        end: 'Jul 2027',
        details: 'Relevant coursework: Data Structures, Operating Systems, Databases, Computer Graphics',
      },
    ],
    experience: [
      {
        id: newId('exp'),
        role: 'Teaching Assistant, Computer Programming Lab',
        company: 'German University in Cairo',
        team: '',
        location: 'Cairo, Egypt',
        start: 'Feb 2025',
        end: 'Present',
        bullets: [
          'Lead weekly Java labs for 60 first-year students and grade assignments with an automated JUnit harness',
          'Wrote 14 debugging exercises now used across all lab groups',
        ],
      },
      {
        id: newId('exp'),
        role: 'Software Engineering Intern',
        company: 'Nile Logistics',
        team: '',
        location: 'Cairo, Egypt',
        start: 'Jun 2026',
        end: 'Sep 2026',
        bullets: [
          'Built a Spring Boot service that tracks 12,000 daily shipments, replacing a nightly batch job and cutting status delays from 24 hours to 5 minutes',
          'Designed PostgreSQL indexes for the order search page, bringing p95 latency down from 1.8 s to 220 ms',
          'Added contract tests with Testcontainers to the CI pipeline, catching 9 breaking API changes before release',
        ],
      },
    ],
    projects: [
      {
        id: newId('prj'),
        name: 'Orbit Renderer',
        tech: 'C++, OpenGL, GLSL',
        kind: '',
        start: 'Jan 2026',
        end: 'Mar 2026',
        link: '',
        bullets: [
          'Wrote a deferred renderer with shadow mapping and SSAO that holds 60 fps with 200 dynamic lights',
          'Profiled draw calls with RenderDoc and batched static meshes, halving frame time on integrated GPUs',
        ],
      },
      {
        id: newId('prj'),
        name: 'Course Helper Bot',
        tech: 'Python, FastAPI, PostgreSQL, React',
        kind: '',
        start: 'Oct 2025',
        end: 'Dec 2025',
        link: '',
        bullets: [
          'Built a web app that answers questions from 300 pages of lecture notes using retrieval and an LLM',
          'Used by 450 students in its first exam season, with answers citing the slide they came from',
        ],
      },
    ],
    skills: [
      { id: newId('skl'), label: 'Languages', items: 'Java, C++, Python, TypeScript, SQL, Luau' },
      { id: newId('skl'), label: 'Frameworks', items: 'Spring Boot, React, FastAPI, OpenGL' },
      { id: newId('skl'), label: 'Developer Tools', items: 'Git, Docker, GitHub Actions, Blender, Maya' },
    ],
    extra: [],
    headings: {},
    order: [],
    origin: 'editor',
    look: 'file',
    skipped: [],
    dropped: [],
    updatedAt: null,
  };
}

const person = (name: string) => {
  return {
    name,
    email: `${name.toLowerCase().replace(' ', '.')}@example.com`,
    phone: '+20 000 000 0000',
    location: 'Cairo, Egypt',
    links: [profileOf(name)],
  };
};

const school = (degree: string, details: string) => [
  {
    id: newId('edu'),
    school: 'Cairo University',
    location: 'Giza, Egypt',
    degree,
    start: 'Sep 2022',
    end: 'Jul 2026',
    details,
  },
];

const job = (role: string, company: string, start: string, end: string, bullets: string[]) => ({
  id: newId('exp'),
  role,
  company,
  team: '',
  location: 'Cairo, Egypt',
  start,
  end,
  bullets,
});

const project = (name: string, tech: string, start: string, end: string, bullets: string[]) => ({
  id: newId('prj'),
  name,
  tech,
  kind: '',
  start,
  end,
  link: '',
  bullets,
});

const skills = (groups: Record<string, string>) =>
  Object.entries(groups).map(([label, items]) => ({ id: newId('skl'), label, items }));

const financeResume = (): Resume => ({
  ...emptyResume('FINANCE'),
  ...person('Mariam Fathy'),
  summary:
    'Accounting graduate with audit and accounting training, 240 invoices tested for real clients and a monthly schedule rebuilt in Excel. Looking for a junior role in audit or financial reporting.',
  education: school(
    'Bachelor of Commerce, Accounting (English Section), Very Good',
    'Relevant coursework: Financial Accounting, Auditing, Corporate Finance, Taxation',
  ),
  experience: [
    job('Audit Intern', 'Nile Audit Partners', 'Jan 2026', 'Apr 2026', [
      'Tested 240 sales invoices for two retail clients and reported 11 exceptions to the audit senior',
      'Prepared bank confirmations for 32 accounts and followed up until 30 were answered on time',
      'Rebuilt the prepaid expenses schedule in Excel, cutting its monthly update from 5 hours to 1',
    ]),
    job('Accounting Trainee', 'Nile Logistics', 'Jul 2025', 'Sep 2025', [
      'Reconciled 3 bank accounts with the general ledger every week and cleared 40 old open items',
      'Posted supplier invoices for 80 vendors and matched them to purchase orders',
      'Prepared the daily cash report for the branch manager and explained every difference above EGP 500',
    ]),
  ],
  projects: [
    project('Valuation of a Listed Food Company', 'Excel, DCF', 'Feb 2026', 'May 2026', [
      'Built a five-year cash flow model with three sales scenarios from the published statements',
      'Compared the result with 5 similar companies and explained the difference in a two-page note',
    ]),
  ],
  skills: skills({
    Accounting: 'IFRS, General Ledger, Bank Reconciliation, Accounts Payable, VAT',
    Finance: 'Financial Modeling, Financial Statement Analysis, Budgeting',
    Tools: 'Excel (pivot tables, Power Query), SAP, Power BI',
  }),
  extra: [{ id: newId('sec'), heading: 'Languages', text: 'Arabic (native), English (fluent)' }],
});

const businessResume = (): Resume => ({
  ...emptyResume('BUSINESS'),
  ...person('Hana Samir'),
  summary:
    'Marketing graduate who grew a food brand on Instagram by 3,800 followers in three months and screened 200 job applications. Looking for a junior role in marketing or human resources.',
  education: school(
    'Bachelor of Business Administration, Marketing, GPA 3.4 of 4.0',
    'Relevant coursework: Consumer Behaviour, Digital Marketing, Human Resources, Operations',
  ),
  experience: [
    job('Marketing Intern', 'Nile Foods', 'Feb 2026', 'May 2026', [
      'Planned 45 posts for a juice brand and grew its Instagram following from 6,000 to 9,800 in three months',
      'Tested 4 Meta ads on a small budget; the best one brought orders at 30% lower cost',
      'Interviewed 25 shop owners and summarised what they asked for in a one-page report',
    ]),
    job('HR Trainee', 'Nile Logistics', 'Jul 2025', 'Sep 2025', [
      'Screened 200 applications for 6 openings and scheduled 48 interviews with the managers',
      'Wrote a first-week checklist that every new driver now gets, so fewer of them call the office for help',
      'Collected the results of an exit survey from 22 employees and presented the three main reasons for leaving',
    ]),
  ],
  projects: [
    project('Online Stationery Shop', 'Instagram, Canva', 'Sep 2024', 'Jun 2025', [
      'Started a shop with a friend and sold 260 orders in one school year',
      'Answered every message within two hours, and a third of the buyers ordered again',
    ]),
  ],
  skills: skills({
    Marketing: 'Social Media Marketing, Meta Ads, Market Research, Content Planning',
    People: 'Talent Acquisition, Interview Scheduling, Onboarding',
    Tools: 'Excel, PowerPoint, Canva, Google Analytics',
  }),
  extra: [{ id: newId('sec'), heading: 'Languages', text: 'Arabic (native), English (fluent)' }],
});

const mechatronicsResume = (): Resume => ({
  ...emptyResume('MECHATRONICS'),
  ...person('Karim Adel'),
  summary:
    'Mechatronics graduate who has programmed Siemens PLCs on a working packaging line and built HMI screens for its operators. Looking for a junior role in automation or maintenance.',
  education: school(
    'Bachelor of Science in Mechatronics Engineering, Very Good',
    'Relevant coursework: Control Systems, PLC and SCADA, Machine Design, Robotics',
  ),
  experience: [
    job('Automation Intern', 'Nile Packaging', 'Jan 2026', 'Apr 2026', [
      'Wrote ladder logic for a carton feeder on a Siemens S7-1200 and cut its false stops from 9 to 2 a week',
      'Built 4 HMI screens that show operators which sensor stopped the line',
      'Checked 110 cables in a control panel against the electrical drawings and corrected 6 wrong labels',
    ]),
    job('Maintenance Trainee', 'Nile Foods', 'Jul 2025', 'Sep 2025', [
      'Logged the stops of 3 filling machines for a month and traced a quarter of them to one loose coupling',
      'Supported the technicians with preventive maintenance on 20 motors and noted worn parts for replacement',
    ]),
  ],
  projects: [
    project('Sorting Conveyor', 'Arduino, SolidWorks', 'Oct 2025', 'Jun 2026', [
      'Designed and built a conveyor that sorts parts by height, 15 parts a minute with 97% correct',
      'Drew the frame in SolidWorks and wired the sensors, motor driver and emergency stop',
      'Presented the machine to a jury of four professors and three engineers from the packaging industry',
    ]),
  ],
  skills: skills({
    Automation: 'Siemens S7-1200, TIA Portal, Ladder Logic, HMI, PID Control',
    Mechanical: 'SolidWorks, AutoCAD, 3D Printing',
    Electrical: 'Control Panels, Arduino, MATLAB/Simulink',
  }),
  extra: [{ id: newId('sec'), heading: 'Languages', text: 'Arabic (native), English (fluent)' }],
});

const SAMPLES: Record<CareerField, () => Resume> = {
  TECH: techResume,
  FINANCE: financeResume,
  BUSINESS: businessResume,
  MECHATRONICS: mechatronicsResume,
};

/** The sample for someone in this field. */
export const sampleResume = (field: CareerField = 'TECH'): Resume => SAMPLES[field]();

export const everySample = (): Resume[] => Object.values(SAMPLES).map((make) => make());
