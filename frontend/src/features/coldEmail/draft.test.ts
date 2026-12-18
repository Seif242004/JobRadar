import { describe, expect, it } from 'vitest';
import { emptyResume, type Resume } from '@/features/resume/model';
import type { JobForTailoring } from '@/features/resume/tailor';
import {
  coldEmailRequestOf,
  guessCompanySite,
  headlineOf,
  mailtoOf,
  subjectFor,
  templateDraft,
} from './draft';

// An invented person and job: real-looking, but nobody's actual CV.
function cv(): Resume {
  return {
    ...emptyResume(),
    name: 'Omar Fathy',
    summary: 'Computer engineering student who builds backend services.',
    education: [
      {
        id: 'edu-1',
        school: 'Nile Institute of Technology',
        location: 'Cairo',
        degree: 'B.Sc. Computer Engineering',
        start: '2022',
        end: '2027',
        details: '',
      },
    ],
    experience: [
      {
        id: 'exp-1',
        role: 'Backend Intern',
        company: 'Delta Pay',
        team: '',
        location: 'Cairo',
        start: 'Jun 2025',
        end: 'Sep 2025',
        bullets: [
          'Built REST endpoints in Java and Spring Boot for the wallet service',
          'Wrote onboarding docs',
        ],
      },
    ],
    projects: [
      {
        id: 'proj-1',
        name: 'Plant Doctor',
        tech: 'Python',
        kind: '',
        start: '',
        end: '',
        link: '',
        bullets: ['Trained a CNN in Python to spot leaf disease'],
      },
    ],
    skills: [{ id: 's1', label: 'Languages', items: 'Java, Python, SQL' }],
  };
}

const job: JobForTailoring = {
  title: 'Backend Engineer (m/f/d) - Cairo',
  company: 'Acme',
  text: 'We build payment APIs in Java and Spring Boot on PostgreSQL.',
};

describe('templateDraft', () => {
  it('says who, what they give and what they want, naming the role', () => {
    const draft = templateDraft(cv(), job);

    expect(draft.subject).toBe('Backend Engineer role at Acme');
    expect(draft.body).toMatch(/^Hi Acme team,/);
    expect(draft.body).toContain(
      "I'm Omar, a Computer Engineering student at Nile Institute of Technology, and I would like to be considered for the Backend Engineer position.",
    );
    expect(draft.body).toContain(
      'At Delta Pay, I built REST endpoints in Java and Spring Boot for the wallet service.',
    );
    expect(draft.body).toContain('My CV is attached.');
    expect(draft.body).toMatch(/Best regards,\nOmar$/);
  });

  it('keeps every rule: short, no hours, no open ask, no links', () => {
    const { body } = templateDraft(cv(), job);
    const words = body.split(/\s+/).length;

    expect(words).toBeGreaterThan(40);
    expect(words).toBeLessThan(140);
    expect(body).not.toMatch(/part[- ]?time|full[- ]?time|hours|opportunit|https?:|www\.|github/i);
  });

  it('writes a plain draft from a CV with no name, school or bullets', () => {
    const draft = templateDraft({ ...emptyResume() }, { title: 'Data Analyst', company: '', text: '' });

    expect(draft.subject).toBe('Data Analyst role');
    expect(draft.body).toBe(
      'Hi,\n\nI would like to be considered for the Data Analyst position.\n\nMy CV is attached. I would welcome a short call to see whether I could help your team.\n\nBest regards,',
    );
  });
});

describe('headlineOf', () => {
  it('prefers the job held now, then the studies', () => {
    const now = cv();
    now.experience[0] = { ...now.experience[0]!, end: 'Present' };
    expect(headlineOf(now)).toBe('Backend Intern at Delta Pay');
    expect(headlineOf(cv())).toBe('Computer Engineering student at Nile Institute of Technology');
  });
});

describe('guessCompanySite', () => {
  it('uses the apply link unless it is a job board, then a company address', () => {
    expect(guessCompanySite({ applyUrl: 'https://careers.acme.com/jobs/1' })).toBe('https://acme.com');
    expect(
      guessCompanySite({ applyUrl: 'https://jobs.lever.co/acme/1', contactEmails: ['hr@acme.io'] }),
    ).toBe('https://acme.io');
    expect(
      guessCompanySite({ applyUrl: 'https://wuzzuf.net/jobs/p/1', contactEmails: ['acme.hr@gmail.com'] }),
    ).toBe(null);
  });
});

describe('coldEmailRequestOf', () => {
  it('sends one CV with its most relevant lines and the site note', () => {
    const body = coldEmailRequestOf(cv(), job, 'Acme builds payment software.');

    expect(body.sender.name).toBe('Omar Fathy');
    expect(body.sender.skills).toEqual(['Java', 'Python', 'SQL']);
    expect(body.sender.highlights[0]).toContain('Spring Boot');
    expect(body.company).toEqual({ note: 'Acme builds payment software.' });
    expect(coldEmailRequestOf(cv(), job, null).company).toBeNull();
  });
});

describe('subjectFor and mailtoOf', () => {
  it('builds a mail link the mail app reads with spaces and line breaks', () => {
    expect(subjectFor({ title: 'QA Engineer', company: 'Nile', text: '' })).toBe('QA Engineer role at Nile');
    const link = mailtoOf('jobs@acme.com', { subject: 'A role', body: 'Hi team,\n\nThanks' });
    expect(link).toBe('mailto:jobs@acme.com?subject=A%20role&body=Hi%20team%2C%0A%0AThanks');
    expect(mailtoOf('', { subject: 'A', body: 'B' })).toBe('mailto:?subject=A&body=B');
  });
});
