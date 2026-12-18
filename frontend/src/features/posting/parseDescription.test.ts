import { describe, expect, it } from 'vitest';
import { parseDescription } from './parseDescription';

describe('parseDescription', () => {
  it('turns headings, bullet lines and wrapped paragraphs into blocks without rewording', () => {
    const text = [
      'Orbit Logistics moves freight across the region.',
      'We are growing the platform team.',
      '',
      'Requirements:',
      '- Java and Spring Boot',
      '• SQL databases',
      '2) Git',
      '',
      'WHAT YOU WILL DO',
      'Build services that track shipments.',
    ].join('\n');
    expect(parseDescription(text)).toEqual([
      {
        kind: 'paragraph',
        text: 'Orbit Logistics moves freight across the region. We are growing the platform team.',
      },
      { kind: 'heading', text: 'Requirements' },
      { kind: 'list', items: ['Java and Spring Boot', 'SQL databases', 'Git'] },
      { kind: 'heading', text: 'WHAT YOU WILL DO' },
      { kind: 'paragraph', text: 'Build services that track shipments.' },
    ]);
  });

  it('keeps a long sentence ending in a colon as text, not a heading', () => {
    const text = 'In this role you will work with our product and data teams on the following:';
    expect(parseDescription(text)).toEqual([{ kind: 'paragraph', text }]);
  });
});
