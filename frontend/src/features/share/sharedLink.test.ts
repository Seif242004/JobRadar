import { describe, expect, it } from 'vitest';
import { bookmarkletHref, isWebLink, readShared, unreadableSite } from './sharedLink';

describe('shared links', () => {
  it('finds the link in the text that Android shares', () => {
    const shared = readShared(
      new URLSearchParams({ text: 'Senior Java Engineer at Acme https://www.linkedin.com/jobs/view/123.' }),
    );
    expect(shared.url).toBe('https://www.linkedin.com/jobs/view/123');
    expect(shared.hint).toBe('Senior Java Engineer at Acme');
  });

  it('prefers the url field and keeps the title as a hint', () => {
    const shared = readShared(
      new URLSearchParams({ url: 'https://wuzzuf.net/jobs/p/x', title: 'Backend dev' }),
    );
    expect(shared).toEqual({ url: 'https://wuzzuf.net/jobs/p/x', hint: 'Backend dev' });
  });

  it('names sites that forbid reading and leaves the rest alone', () => {
    expect(unreadableSite('https://eg.linkedin.com/jobs/view/1')).toBe('LinkedIn');
    expect(unreadableSite('https://wuzzuf.net/jobs/p/1')).toBeNull();
    expect(unreadableSite('not a link')).toBeNull();
  });

  it('accepts only web links', () => {
    expect(isWebLink('https://bayt.com/en/job/1')).toBe(true);
    expect(isWebLink('javascript:alert(1)')).toBe(false);
    expect(isWebLink('bayt.com')).toBe(false);
  });

  it('builds a bookmarklet that reads only the address and the title', () => {
    const href = bookmarkletHref('https://seif242004.github.io/JobRadar/share');
    expect(new URL(href).protocol).toBe('javascript:');
    expect(href).toContain(encodeURIComponent('https://seif242004.github.io/JobRadar/share'));
    expect(() => bookmarkletHref("javascript:alert('x')")).toThrow();
    expect(href).toContain('location.href');
    expect(href).toContain('document.title');
    expect(href).not.toContain('document.body');
  });
});
