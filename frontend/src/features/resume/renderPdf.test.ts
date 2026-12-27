import { describe, expect, it } from 'vitest';
import { emptyResume } from './model';
import { sampleResume } from './samples';
import { cvFileName, toRenderRequest } from './renderPdf';

describe('toRenderRequest', () => {
  it('sends the CV in its own order, with its own headings and nothing added', () => {
    const r = sampleResume();
    r.headings = { projects: 'Selected Projects' };
    const body = toRenderRequest(r, 'cv.pdf');
    expect(body.name).toBe(r.name);
    expect(body.filename).toBe('cv.pdf');
    expect(body.sections.map((s) => s.title)).toContain('Selected Projects');
    const kinds = Object.fromEntries(body.sections.map((s) => [s.title, s.kind]));
    expect(kinds['Selected Projects']).toBe('entries');
    const email = body.contacts.find((c) => c.text === r.email.trim());
    expect(email?.url).toBe(`mailto:${r.email.trim()}`);
    for (const s of body.sections) {
      if (s.kind === 'entries')
        for (const e of s.entries) expect(e.bullets.every((b) => b.trim())).toBe(true);
    }
  });

  it('keeps a long CV inside what the server accepts', () => {
    const r = emptyResume();
    r.name = 'Test Person';
    r.experience = Array.from({ length: 40 }, (_, i) => ({
      id: `e${i}`,
      role: 'Engineer',
      company: 'Co',
      team: '',
      location: '',
      start: '2024',
      end: '2025',
      bullets: Array.from({ length: 20 }, () => 'x'.repeat(900)),
    }));
    r.links = Array.from({ length: 20 }, (_, i) => ({ label: `link ${i}`, url: `example.com/${i}` }));
    const body = toRenderRequest(r);
    const exp = body.sections.find((s) => s.kind === 'entries');
    expect(exp?.kind === 'entries' && exp.entries.length).toBe(30);
    expect(exp?.kind === 'entries' && exp.entries[0]?.bullets.length).toBe(15);
    expect(exp?.kind === 'entries' && exp.entries[0]?.bullets[0]?.length).toBe(800);
    expect(body.contacts).toHaveLength(12);
    expect(body.contacts[0]?.url).toBe('https://example.com/0');
  });

  it('leaves out empty sections', () => {
    const r = emptyResume();
    r.name = 'Only A Name';
    expect(toRenderRequest(r).sections).toEqual([]);
  });
});

describe('cvFileName', () => {
  it('joins the parts and drops letters a file system refuses', () => {
    expect(cvFileName('Seif Tamer', 'Acme / Labs')).toBe('Seif Tamer - Acme Labs.pdf');
    expect(cvFileName('', null)).toBe('CV.pdf');
  });
});
