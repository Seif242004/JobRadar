import { describe, expect, it } from 'vitest';
import { parseResumeText } from './parse';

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

  it('leaves a one-word city with the company instead of calling it a team', () => {
    expect(r.experience[0]).toMatchObject({ role: 'Backend Intern', company: 'Acme, Cairo', team: '' });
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
});
