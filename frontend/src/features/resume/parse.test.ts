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
