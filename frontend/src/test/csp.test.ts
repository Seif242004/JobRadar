import { describe, expect, it } from 'vitest';
import { apiOrigin, contentSecurityPolicy } from '../../csp';

describe('content security policy', () => {
  it('allows scripts only from the site and talks only to itself and the API', () => {
    const policy = contentSecurityPolicy('https://jobradar-lite-latest.onrender.com/api/');
    expect(policy).toContain("script-src 'self'");
    expect(policy).not.toContain('unsafe-eval');
    expect(policy).toContain("connect-src 'self' https://jobradar-lite-latest.onrender.com");
    expect(policy).toContain("object-src 'none'");
  });

  it('keeps connect-src to the site when the API is on the same origin', () => {
    expect(contentSecurityPolicy(undefined)).toContain("connect-src 'self';");
    expect(contentSecurityPolicy('')).toContain("connect-src 'self';");
  });

  it('ignores an API base that is not a web address', () => {
    expect(apiOrigin('/api')).toBeNull();
    expect(apiOrigin('javascript:alert(1)')).toBeNull();
    expect(apiOrigin('http://localhost:8080/api')).toBe('http://localhost:8080');
  });
});
