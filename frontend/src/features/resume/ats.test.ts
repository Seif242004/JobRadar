import { describe, expect, it } from 'vitest';
import { analyze } from './ats';
import { extractKeywords, mentions, normalize } from './keywords';
import { emptyResume, type Resume } from './model';
import { sampleResume } from './samples';

const JOB = `Working Student Backend (Java / Spring Boot) - Berlin
We are looking for a working student to join our platform team. You will build REST APIs with Java and
Spring Boot, store data in PostgreSQL, and ship with Docker and Kubernetes. Experience with Kafka is a plus.
You write tests and care about clean code. Our platform runs on AWS. Spring 2027 start.`;

const check = (r: Resume, id: string) => analyze(r).checks.find((c) => c.id === id)!;

describe('keyword extraction', () => {
  it('finds the skills a posting names, preferring the longer phrase', () => {
    const terms = extractKeywords(JOB).map((k) => k.term);
    expect(terms).toEqual(
      expect.arrayContaining([
        'java',
        'spring boot',
        'postgresql',
        'docker',
        'kubernetes',
        'kafka',
        'aws',
        'rest',
      ]),
    );
    expect(terms).not.toContain('spring');
  });

  it('does not read everyday words as skills', () => {
    const terms = extractKeywords(
      'Tell us about the rest of your week. Go ahead and excel at what you can do.',
    ).map((k) => k.term);
    expect(terms).not.toContain('rest');
    expect(terms).not.toContain('excel');
    expect(terms).not.toContain('can');
    expect(terms).not.toContain('c');
  });

  it('knows what finance, business and factory postings ask for', () => {
    const terms = extractKeywords(
      'You know SAP, Odoo and Power BI. Payroll, budgeting and e-invoicing. Quality control, root cause analysis and GMP. Salesforce, negotiation.',
    ).map((k) => k.term);
    expect(terms).toEqual(
      expect.arrayContaining([
        'sap',
        'odoo',
        'power bi',
        'payroll',
        'budgeting',
        'e-invoicing',
        'quality control',
        'root cause analysis',
        'gmp',
        'salesforce',
        'negotiation',
      ]),
    );
    expect(extractKeywords('Trees need sap and yarn to grow.').map((k) => k.term)).not.toContain('sap');
  });

  it('does not miss a skill offered beside one the CV has', () => {
    const r = emptyResume();
    r.skills = [{ id: 's', label: 'Tools', items: 'SAP FI, Excel' }];
    const missing = (job: string) => analyze(r, job).keywords.filter((k) => !k.found && k.skill);
    expect(missing('Experience with an ERP system such as SAP or Oracle.').map((k) => k.term)).toEqual([]);
    expect(missing('Experience with SAP and Oracle.').map((k) => k.term)).toEqual(['oracle']);
    expect(missing('Tableau/Excel dashboards.')).toEqual([]);
  });

  it('adds words the posting repeats, but not filler', () => {
    const terms = extractKeywords(
      'Telemetry pipelines. You will own telemetry dashboards and telemetry alerts. Team team team.',
    ).map((k) => k.term);
    expect(terms).toContain('telemetry');
    expect(terms).not.toContain('team');
  });
});

describe('matching', () => {
  it('matches whole words and terms with symbols', () => {
    const h = normalize('Wrote C++ and C# services; used CI/CD and Node.js.');
    expect(mentions(h, 'c++')).toBe(true);
    expect(mentions(h, 'c#')).toBe(true);
    expect(mentions(h, 'ci/cd')).toBe(true);
    expect(mentions(h, 'node.js')).toBe(true);
    expect(mentions(h, 'c')).toBe(false);
  });

  it('counts an alias as a match', () => {
    const r = sampleResume();
    r.skills = [{ id: 's', label: 'Tools', items: 'Postgres, K8s' }];
    const report = analyze(r, 'Experience with PostgreSQL and Kubernetes.');
    expect(
      report.keywords
        .filter((k) => k.found)
        .map((k) => k.term)
        .sort(),
    ).toEqual(['kubernetes', 'postgresql']);
  });
});

describe('format checks', () => {
  it('scores the sample CV well', () => {
    const report = analyze(sampleResume());
    expect(report.formatScore).toBeGreaterThanOrEqual(85);
    expect(report.keywordScore).toBeNull();
  });

  it('gives an empty CV a low score with fixes for each gap', () => {
    const report = analyze(emptyResume());
    expect(report.score).toBeLessThan(25);
    expect(check(emptyResume(), 'contact').fixes[0]).toMatch(/name is missing/);
    expect(check(emptyResume(), 'contact').fixes).toHaveLength(4);
    expect(check(emptyResume(), 'sections').fixes.join()).toMatch(/Education/);
  });

  it('flags weak openers, pronouns and bullets with no numbers', () => {
    const r = sampleResume();
    r.projects = [];
    r.experience = r.experience.slice(0, 1);
    r.experience[0]!.bullets = [
      'Responsible for the backend of our app',
      'I worked with my team on many features',
      'Helped the team',
    ];
    expect(check(r, 'actionVerbs').score).toBeLessThan(1);
    expect(check(r, 'pronouns').fixes.length).toBeGreaterThan(0);
    expect(check(r, 'quantified').score).toBeLessThan(1);
    expect(check(r, 'bulletLength').score).toBeLessThan(1);
  });

  it('wants dates written one way', () => {
    const r = sampleResume();
    r.experience[0]!.start = '06/2026';
    expect(check(r, 'dates').fixes[0]).toMatch(/different ways/);
  });

  it('flags emoji and symbols', () => {
    const r = sampleResume();
    r.projects[0]!.bullets[0] = '🚀 Shipped a renderer ★';
    expect(check(r, 'characters').score).toBe(0);
  });
});

describe('the full report', () => {
  it('blends keywords and format, and lists what is missing', () => {
    const report = analyze(sampleResume(), JOB);
    const missing = report.keywords.filter((k) => !k.found).map((k) => k.term);
    expect(missing).toEqual(expect.arrayContaining(['kafka', 'aws', 'kubernetes']));
    expect(report.keywordScore).toBeGreaterThan(0);
    expect(report.score).toBe(Math.round((report.formatScore + report.keywordScore!) / 2));
  });
});
