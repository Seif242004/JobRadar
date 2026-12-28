import { describe, expect, it } from 'vitest';
import { cvFileName } from './fileName';

describe('cvFileName', () => {
  it('joins the parts and drops letters a file system refuses', () => {
    expect(cvFileName('Seif Tamer', 'Acme / Labs')).toBe('Seif Tamer - Acme Labs.pdf');
    expect(cvFileName('', null)).toBe('CV.pdf');
  });
});
