import { describe, expect, it } from 'vitest';
import { siteName } from './siteName';

describe('siteName', () => {
  it('names the job boards people know', () => {
    expect(siteName('https://www.linkedin.com/jobs/view/1')).toBe('LinkedIn');
    expect(siteName('https://wuzzuf.net/jobs/p/abc')).toBe('Wuzzuf');
    expect(siteName('https://boards.greenhouse.io/acme/jobs/1')).toBe('Greenhouse');
    expect(siteName('https://jobs.lever.co/acme/2')).toBe('Lever');
    expect(siteName('https://career5.successfactors.eu/career?company=x')).toBe('SAP SuccessFactors');
    expect(siteName('https://apply.workable.com/acme/j/3')).toBe('Workable');
  });

  it('falls back to the host of a company careers page', () => {
    expect(siteName('https://www.careers.acme.example/jobs/42')).toBe('acme.example');
    expect(siteName('https://jobs.example/42')).toBe('jobs.example');
  });

  it('does not match a board name in the middle of another host', () => {
    expect(siteName('https://notlinkedin.com.evil.example/x')).toBe('notlinkedin.com.evil.example');
  });

  it('returns null for anything that is not a web link', () => {
    expect(siteName(null)).toBeNull();
    expect(siteName('mailto:jobs@acme.example')).toBeNull();
    expect(siteName('not a url')).toBeNull();
  });
});
