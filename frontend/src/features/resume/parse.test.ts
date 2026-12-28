import { describe, expect, it } from 'vitest';
import { parseResumeText, type ResumeLine } from './parse';
import { mostlyArabic } from './readPdf';

// The text of a CV in Jake's layout, as the PDF reader gives it (a tab marks a right-aligned part).
const JAKE = [
  'Jake Ryan',
  '123-456-7890 | jake@su.edu | linkedin.com/in/jake | github.com/jake',
  'Education',
  'Southwestern University\tGeorgetown, TX',
  'Bachelor of Arts in Computer Science, Minor in Business\tAug. 2018 – May 2021',
  'Experience',
  'Undergraduate Research Assistant\tJune 2020 – Present',
  'Texas A&M University\tCollege Station, TX',
  '• Developed a REST API using FastAPI and PostgreSQL to store data from learning management',
  'systems',
  '• Explored ways to visualize GitHub collaboration in a classroom setting',
  'IT Support Specialist\tSep. 2018 – Present',
  'Southwestern University\tGeorgetown, TX',
  '• Communicate with managers to set up campus computers used on campus',
  'Projects',
  'Gitlytics | Python, Flask, React, PostgreSQL, Docker\tJune 2020 – Present',
  '• Developed a full-stack web application using Flask serving a REST API with React as the frontend',
  'Technical Skills',
  'Languages: Java, Python, C/C++, SQL (Postgres), JavaScript, HTML/CSS, R',
  'Frameworks: React, Node.js, Flask, JUnit, WordPress, Material-UI, FastAPI',
];

describe('parseResumeText', () => {
  const r = parseResumeText(JAKE);

  it('reads the header', () => {
    expect(r.name).toBe('Jake Ryan');
    expect(r.email).toBe('jake@su.edu');
    expect(r.phone).toBe('123-456-7890');
    expect(r.links.map((l) => l.label)).toEqual(['linkedin.com/in/jake', 'github.com/jake']);
  });

  it('reads education with its place and dates', () => {
    expect(r.education).toHaveLength(1);
    expect(r.education[0]).toMatchObject({
      school: 'Southwestern University',
      location: 'Georgetown, TX',
      degree: 'Bachelor of Arts in Computer Science, Minor in Business',
      start: 'Aug. 2018',
      end: 'May 2021',
    });
  });

  it('reads each job, joining a bullet that wrapped onto the next line', () => {
    expect(r.experience).toHaveLength(2);
    expect(r.experience[0]).toMatchObject({
      role: 'Undergraduate Research Assistant',
      company: 'Texas A&M University',
      location: 'College Station, TX',
      start: 'June 2020',
      end: 'Present',
    });
    expect(r.experience[0]!.bullets).toEqual([
      'Developed a REST API using FastAPI and PostgreSQL to store data from learning management systems',
      'Explored ways to visualize GitHub collaboration in a classroom setting',
    ]);
    expect(r.experience[1]!.company).toBe('Southwestern University');
  });

  it('reads projects and skills', () => {
    expect(r.projects[0]).toMatchObject({
      name: 'Gitlytics',
      tech: 'Python, Flask, React, PostgreSQL, Docker',
      end: 'Present',
    });
    expect(r.projects[0]!.bullets).toHaveLength(1);
    expect(r.skills.map((s) => s.label)).toEqual(['Languages', 'Frameworks']);
  });

  it('returns an empty CV for text it cannot place', () => {
    const empty = parseResumeText(['hello']);
    expect(empty.experience).toEqual([]);
    expect(empty.name).toBe('hello');
  });
});

describe('sections a CV names its own way', () => {
  const r = parseResumeText([
    'Sara Adel',
    'sara@example.com',
    'PROFILE',
    'Backend developer who likes small, fast services.',
    'EDUCATION',
    'BSc Computer Science · Cairo University\t2020 – 2024',
    'AI & MACHINE LEARNING PROJECTS',
    'Leaf Doctor · PyTorch, FastAPI\tCapstone Project',
    '• Classifies 38 plant diseases from phone photos at 94% accuracy.',
    'EXPERIENCE',
    'Backend Intern · Acme, Cairo\tJul 2023 – Sep 2023',
    '• Wrote billing jobs in Go.',
    'LEADERSHIP',
    'Chair · IEEE Student Branch\t2022 – 2023',
    '• Ran 12 workshops for 400 students.',
    'CERTIFICATIONS',
    'AWS Certified Cloud Practitioner (2023)',
  ]);

  it('files a free-form projects heading as projects, not under the section above it', () => {
    expect(r.education).toHaveLength(1);
    expect(r.education[0]).toMatchObject({ degree: 'BSc Computer Science', school: 'Cairo University' });
    expect(r.projects.map((p) => [p.name, p.tech, p.kind])).toEqual([
      ['Leaf Doctor', 'PyTorch, FastAPI', 'Capstone Project'],
    ]);
    expect(r.headings.projects).toBe('AI & Machine Learning Projects');
  });

  it('keeps the summary and every section it has no form for, in page order', () => {
    expect(r.summary).toBe('Backend developer who likes small, fast services.');
    expect(r.headings.summary).toBe('Profile');
    expect(r.extra.map((x) => [x.heading, x.text])).toEqual([
      ['Leadership', 'Chair · IEEE Student Branch\t2022 – 2023\n• Ran 12 workshops for 400 students.'],
      ['Certifications', 'AWS Certified Cloud Practitioner (2023)'],
    ]);
    expect(r.order.slice(0, 4)).toEqual(['summary', 'education', 'projects', 'experience']);
    expect(r.order).toHaveLength(6);
  });

  it('gives a one-word city its own field instead of calling it a team', () => {
    expect(r.experience[0]).toMatchObject({
      role: 'Backend Intern',
      company: 'Acme',
      location: 'Cairo',
      team: '',
    });
  });
});

describe('CVs from outside tech', () => {
  const cv = (experience: string, education: string, skills: string, courses: string) =>
    parseResumeText([
      'Mona Ali',
      'mona@example.com | +20 100 000 0000 | Cairo, Egypt',
      education,
      'Cairo University\tSep 2022 – Jul 2026',
      'Bachelor of Commerce, Accounting',
      experience,
      'Audit Trainee\tJul 2025 – Sep 2025',
      'Nile Audit Partners',
      '• Tested 120 invoices against contracts',
      skills,
      'Accounting: IFRS, VAT',
      courses,
      'Financial Modeling, 2026',
    ]);

  it.each([
    ['Summer Training', 'Educational Background', 'Computer Skills', 'Courses & Certifications'],
    ['Internships and Training', 'Academic Qualifications', 'Key Skills', 'Professional Certificates'],
    ['Work Experience & Internships', 'Education', 'Skills & Competencies', 'Certifications and Courses'],
    ['PRACTICAL TRAINING', 'ACADEMIC BACKGROUND', 'AREAS OF EXPERTISE', 'TRAINING COURSES'],
  ])('reads "%s", "%s", "%s" and "%s"', (...headings) => {
    const read = cv(...headings);
    expect(read.education[0]?.school).toBe('Cairo University');
    expect(read.experience).toHaveLength(1);
    expect(read.experience[0]).toMatchObject({ role: 'Audit Trainee', company: 'Nile Audit Partners' });
    expect(read.experience[0]?.bullets).toEqual(['Tested 120 invoices against contracts']);
    expect(read.skills).toMatchObject([{ label: 'Accounting', items: 'IFRS, VAT' }]);
    expect(read.extra).toHaveLength(1);
  });

  it('reads a graduation project as a project', () => {
    const read = parseResumeText([
      'Omar Nabil',
      'Graduation Project',
      'Company Valuation | Excel\t2026',
      '• Built a cash flow model',
    ]);
    expect(read.projects[0]).toMatchObject({ name: 'Company Valuation', tech: 'Excel' });
  });

  it('keeps every word of a line that ends like a place, or has a second date', () => {
    const cv = parseResumeText([
      'Mona Adel',
      'EDUCATION',
      'Delta University\tMansoura, Egypt',
      'BSc Computer Engineering\tSep 2022 – Jul 2027',
      'Relevant coursework: Data Structures, Operating Systems, Databases, Computer Graphics',
      'Exchange semester, Jan 2025 – Jun 2025',
    ]);
    expect(cv.education[0]?.location).toBe('Mansoura, Egypt');
    expect(cv.education[0]?.details).toContain('Operating Systems, Databases, Computer Graphics');
    expect(cv.education.map((e) => `${e.school} ${e.degree} ${e.details} ${e.start}`).join(' ')).toMatch(
      /Jan 2025/,
    );
  });

  /** A line as the PDF reader gives it. */
  const at = (text: string, size = 10.5, more: Partial<ResumeLine> = {}): ResumeLine => ({
    text,
    x: 40,
    textX: 40,
    right: 40 + text.length * 5,
    size,
    ...more,
  });

  it('reads jobs told in paragraphs, one point to a sentence', () => {
    const full = { right: 550 };
    const cv = parseResumeText([
      at('FARIDA NABIL', 18),
      at('Heliopolis, Cairo · 01115550122 · farida.nabil@example.com'),
      at('EXPERIENCE', 12, { bold: true }),
      at('Junior Accountant, Karnak Traders, Cairo (February 2024 – Present)', 10.5, { bold: true }),
      at('I am responsible for the daily entries and I prepare the reconciliation of 4 banks. I', 10.5, full),
      at('also handle the invoices of the suppliers.'),
      at('Accounting Trainee, Lotus Audit, Giza (July 2023 – September 2023)', 10.5, { bold: true }),
      at('I was learning how to review the vouchers.'),
      at('EDUCATION', 12, { bold: true }),
      at('Bachelor of Commerce, English Section, Heliopolis Commerce Institute, 2023, Grade: Very Good'),
    ]);
    expect(cv.experience).toMatchObject([
      {
        role: 'Junior Accountant',
        company: 'Karnak Traders',
        location: 'Cairo',
        end: 'Present',
        bullets: [
          'I am responsible for the daily entries and I prepare the reconciliation of 4 banks.',
          'I also handle the invoices of the suppliers.',
        ],
      },
      { role: 'Accounting Trainee', company: 'Lotus Audit', location: 'Giza' },
    ]);
    expect(cv.education[0]).toMatchObject({
      school: 'Heliopolis Commerce Institute',
      degree: 'Bachelor of Commerce, English Section',
      end: '2023',
      details: 'Grade: Very Good',
    });
  });

  it('reads the Google Docs template: company, city and role on one line, dates under it', () => {
    const cv = parseResumeText([
      at('Youssef Hany', 26),
      at('12 Garden Street, Maadi, Cairo', 9),
      at('youssef.hany@example.com', 9),
      at('EXPERIENCE', 12, { bold: true }),
      at('Coral Software, Cairo — Backend Intern', 10.5, { bold: true }),
      at('JULY 2025 - SEPTEMBER 2025', 8.5),
      at('Developed REST endpoints in Node.js for the booking service.'),
      at('Wrote unit tests and fixed 12 bugs.'),
      at('EDUCATION', 12, { bold: true }),
      at('Maadi Engineering University, Cairo — BSc Computer Engineering', 10.5, { bold: true }),
      at('SEPTEMBER 2021 - JUNE 2026', 8.5),
    ]);
    expect(cv.location).toBe('Maadi, Cairo');
    expect(cv.experience[0]).toMatchObject({
      role: 'Backend Intern',
      company: 'Coral Software',
      location: 'Cairo',
    });
    expect(cv.experience[0]?.bullets).toHaveLength(2);
    expect(cv.education[0]).toMatchObject({
      school: 'Maadi Engineering University',
      degree: 'BSc Computer Engineering',
      location: 'Cairo',
    });
  });

  it('reads numbered sections, labels between a job and its points, and dates in brackets', () => {
    const head = (text: string) => at(text, 12.5, { bold: true });
    const point = (text: string, x = 60) => at(text, 10.5, { x, textX: x });
    const cv = parseResumeText([
      at('Bassem Lotfy', 20, { bold: true }),
      at('bassem.lotfy@example.com, 0109 555 0199, Mansoura'),
      head('1. Education'),
      at('BSc in Business Informatics, Mansoura Management Institute (2021-2025), GPA 3.1'),
      head('2. Work Experience'),
      at('2.1 Customer Support Agent, Blue Call, Mansoura, 03/2025 - now', 10.5, { bold: true }),
      at('Responsibilities:'),
      point('Answered 60 calls a day'),
      at('Achievements:'),
      point('Named agent of the month'),
      point('Given a prize in June 2025'),
      head('3. Skills'),
      at('• SQL\t• Python\t• Power BI'),
      at('• Excel\t• Tableau\t• R'),
    ]);
    expect(cv.education[0]).toMatchObject({
      school: 'Mansoura Management Institute',
      degree: 'BSc in Business Informatics',
      start: '2021',
      end: '2025',
      details: 'GPA 3.1',
    });
    expect(cv.experience).toHaveLength(1);
    expect(cv.experience[0]).toMatchObject({
      role: 'Customer Support Agent',
      company: 'Blue Call',
      location: 'Mansoura',
      bullets: ['Answered 60 calls a day', 'Named agent of the month', 'Given a prize in June 2025'],
    });
    expect(cv.skills[0]?.items).toBe('SQL, Python, Power BI, Excel, Tableau, R');
    expect(cv.extra).toEqual([]);
  });

  it('reads the length of a job and the way of working after its dates and place', () => {
    const cv = parseResumeText([
      at('Rana Emad', 20, { bold: true }),
      at('EXPERIENCE', 12, { bold: true }),
      at('Data Analyst Intern', 10.5, { bold: true }),
      at('Orbit Foods'),
      at('Jun 2025 - Aug 2025 · 3 mos'),
      at('Giza, Egypt · Hybrid'),
      at('• Built a sales dashboard for 4 managers'),
      at('Automation Trainee | Delta Glass', 10.5, { bold: true }),
      at('Aug 2024 – Sep 2024 | Sadat City'),
      at('• Replaced 12 sensors'),
    ]);
    expect(cv.experience).toMatchObject([
      {
        role: 'Data Analyst Intern',
        company: 'Orbit Foods',
        end: 'Aug 2025',
        location: 'Giza, Egypt · Hybrid',
      },
      { role: 'Automation Trainee', company: 'Delta Glass', end: 'Sep 2024', location: 'Sadat City' },
    ]);
  });

  it('reads the title under a name or at the start of the contact line, and takes no school for one', () => {
    const title = (...lines: string[]) =>
      parseResumeText([at('Rana Emad', 20), ...lines.map((l) => at(l)), at('EXPERIENCE', 12)]).headline;
    expect(title('Junior Data Analyst', 'rana@example.com')).toBe('Junior Data Analyst');
    expect(title('Data Analyst | Cairo, Egypt | rana@example.com')).toBe('Data Analyst');
    expect(title('Cairo, Egypt | rana@example.com')).toBe('');
    expect(title('Cairo University', 'rana@example.com')).toBe('');
  });

  it('gives each numbered project its own entry', () => {
    const cv = parseResumeText([
      'AHMED SAMY',
      'CAIRO - 01005550133 - AHMED.SAMY@EXAMPLE.COM',
      'PROJECTS:',
      '1- LIBRARY SYSTEM: BUILT A WEBSITE USING PHP AND MYSQL.',
      '2- CHAT APPLICATION: MADE A CHAT APP USING FLUTTER.',
    ]);
    expect(cv.location).toBe('Cairo');
    expect(cv.projects.map((p) => [p.name, p.bullets])).toEqual([
      ['LIBRARY SYSTEM', ['BUILT A WEBSITE USING PHP AND MYSQL.']],
      ['CHAT APPLICATION', ['MADE A CHAT APP USING FLUTTER.']],
    ]);
  });

  it('finds the parts of a CV that names none of its sections', () => {
    const cv = parseResumeText([
      at('Tarek Mostafa', 15, { bold: true }),
      at('tarek.m@example.com 01205550144 Alexandria'),
      at('I worked at Coast Pumps as a maintenance trainee in July 2024.'),
      at('I know AutoCAD and SolidWorks. I like the sea.'),
      at('BSc Mechanical Engineering, Coast University, 2024'),
    ]);
    expect(cv).toMatchObject({ name: 'Tarek Mostafa', location: 'Alexandria', summary: 'I like the sea.' });
    expect(cv.experience[0]).toMatchObject({ role: 'Maintenance trainee', company: 'Coast Pumps' });
    expect(cv.education[0]).toMatchObject({ school: 'Coast University', end: '2024' });
    expect(cv.skills[0]?.items).toBe('AutoCAD, SolidWorks');
    expect(cv.order).toEqual(['summary', 'experience', 'education', 'skills']);
  });

  it('reads LinkedIn’s own PDF, whose side column comes before the name', () => {
    // The main column stands to the right of the side one.
    const main = (text: string, size = 10.5, bold = false) =>
      at(text, size, { x: 220, textX: 220, right: 220 + text.length * 5, bold });
    const cv = parseResumeText([
      at('Contact', 13),
      at('hana.fathy@example.com'),
      at('Top Skills', 13),
      at('Financial Analysis'),
      at('Microsoft Excel'),
      at('Languages', 13),
      at('Arabic (Native or Bilingual)'),
      main('Hana Fathy', 24),
      main('Finance Student'),
      main('Cairo, Egypt'),
      main('Experience', 13),
      main('Lotus Audit', 12, true),
      main('Audit Intern', 11.5),
      main('July 2026 - September 2026 (3 months)'),
      main('Cairo, Egypt'),
      main('Tested 60 expense claims against receipts and logged 9 exceptions.'),
      main('Student Finance Club', 12, true),
      main('Treasurer', 11.5),
      main('October 2025 - Present (1 year 3 months)'),
      main('Kept the accounts of a 40-member club.'),
      main('Education', 13),
      main('Nile Valley University', 12, true),
      main('Bachelor of Commerce, Finance · (September 2023 - June 2027)'),
    ]);
    expect(cv.name).toBe('Hana Fathy');
    expect(cv.location).toBe('Cairo, Egypt');
    expect(cv.experience.map((e) => [e.company, e.role, e.start, e.end])).toEqual([
      ['Lotus Audit', 'Audit Intern', 'July 2026', 'September 2026'],
      ['Student Finance Club', 'Treasurer', 'October 2025', 'Present'],
    ]);
    expect(cv.experience[0]?.bullets).toEqual([
      'Tested 60 expense claims against receipts and logged 9 exceptions.',
    ]);
    expect(cv.education[0]).toMatchObject({
      school: 'Nile Valley University',
      degree: 'Bachelor of Commerce, Finance',
      start: 'September 2023',
      end: 'June 2027',
    });
    expect(cv.skills[0]?.items).toBe('Financial Analysis, Microsoft Excel');
  });

  it('reads a Europass CV: labels in one row, whole dates first, the job in bold', () => {
    const cv = parseResumeText([
      at('Omar Zaki', 20),
      at('Date of birth: 04/05/2003 Phone number: (+20) 1005550188 (Mobile) Email'),
      at('address: omar.zaki@example.com Address: 10th of Ramadan, Egypt (Home)'),
      at('WORK EXPERIENCE', 11.5),
      at('01/07/2026 – 30/09/2026 10th of Ramadan, Egypt'),
      at('MAINTENANCE TRAINEE DELTA PACKAGING', 10.5, { strong: 'MAINTENANCE TRAINEE' }),
      at('• Replaced worn bearings on 4 packing lines'),
      at('EDUCATION AND TRAINING', 11.5),
      at('09/2022 – CURRENT Cairo, Egypt'),
      at('BSC MECHATRONICS ENGINEERING Corniche University', 10.5, {
        strong: 'BSC MECHATRONICS ENGINEERING',
      }),
    ]);
    expect(cv).toMatchObject({
      name: 'Omar Zaki',
      email: 'omar.zaki@example.com',
      phone: '(+20) 1005550188',
      location: '10th of Ramadan, Egypt',
    });
    expect(cv.experience[0]).toMatchObject({
      role: 'MAINTENANCE TRAINEE',
      company: 'DELTA PACKAGING',
      location: '10th of Ramadan, Egypt',
      start: '01/07/2026',
      end: '30/09/2026',
    });
    expect(cv.education[0]).toMatchObject({
      school: 'Corniche University',
      degree: 'BSC MECHATRONICS ENGINEERING',
      end: 'Present',
    });
  });

  it('keeps a degree’s subject with the degree, with the university on its own line', () => {
    const cv = parseResumeText([
      at('Mona Adel', 18),
      at('Education', 13),
      at('Bachelor of Commerce, Accounting'),
      at('Zagazig University'),
    ]);
    expect(cv.education[0]).toMatchObject({
      school: 'Zagazig University',
      degree: 'Bachelor of Commerce, Accounting',
    });
  });

  it('reads a table of personal data and an education written as a list', () => {
    const cv = parseResumeText([
      at('CURRICULUM VITAE', 18),
      at('PERSONAL DATA:-', 12),
      at('Name\tKarim Adel Nasr'),
      at('Marital Status\tSingle'),
      at('Address\tShubra El Kheima, Egypt'),
      at('Mobile\t01005550166'),
      at('E-mail\tkarim.nasr@example.com'),
      at('EDUCATION:-', 12),
      at('- Bachelor of Engineering, Mechatronics Department, Benha University.'),
      at('- Graduation year: 2026'),
      at('- Grade: Very Good'),
    ]);
    expect(cv).toMatchObject({
      name: 'Karim Adel Nasr',
      phone: '01005550166',
      email: 'karim.nasr@example.com',
      location: 'Shubra El Kheima, Egypt',
    });
    expect(cv.education[0]).toMatchObject({
      degree: 'Bachelor of Engineering',
      school: 'Mechatronics Department, Benha University',
      end: '2026',
      details: 'Grade: Very Good',
    });
  });

  it('knows a company and its city, a subject that starts like a month, and points without a dot', () => {
    const wide = { right: 540 };
    const inner = { x: 60, textX: 60 };
    const cv = parseResumeText([
      at('Dina Lotfy', 19),
      at('Experience', 12.5),
      at('Operations Trainee\tJan 2026 – Jun 2026', 10.5, wide),
      at('Pyramid Couriers, Cairo'),
      at('Prepared the monthly report for five branch managers and explained each change', 10.5, {
        ...inner,
        right: 520,
      }),
      at('Answered customer calls and wrote down every complaint with its date', 10.5, inner),
      at('Education', 12.5),
      at('BBA, Marketing\t2022 – 2026', 10.5, wide),
      at('Corniche University of Technology'),
    ]);
    expect(cv.experience[0]).toMatchObject({ company: 'Pyramid Couriers', location: 'Cairo' });
    expect(cv.experience[0]?.bullets).toHaveLength(2);
    expect(cv.education[0]).toMatchObject({
      degree: 'BBA, Marketing',
      school: 'Corniche University of Technology',
      start: '2022',
      end: '2026',
    });
  });

  it('tells an Arabic CV from an English one with some Arabic in it', () => {
    expect(mostlyArabic('سلمى حسين الخبرة العملية salma@example.com')).toBe(true);
    expect(mostlyArabic('Salma Hussein سلمى, accountant in Cairo')).toBe(false);
  });
});
