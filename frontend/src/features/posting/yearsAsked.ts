const FIGURE = '(?:\\d{1,2}|one|two|three|four|five|six|seven|eight|nine|ten)';
const YEARS = new RegExp(
  `(?<![\\d.,\\w])(${FIGURE})(?:\\s*\\(\\d{1,2}\\))?(\\s*(?:\\+|plus\\b|or more\\b))?` +
    `(?:\\s*(?:years?\\s*)?(?:[-\u2010-\u2015]|to\\b)\\s*(${FIGURE})(?:\\s*\\(\\d{1,2}\\))?\\s*\\+?)?\\s*(?:years?|yrs?)\\b`,
  'gi',
);
const WORDS = ['', 'one', 'two', 'three', 'four', 'five', 'six', 'seven', 'eight', 'nine', 'ten'];

const number = (figure: string) => {
  const word = WORDS.indexOf(figure.toLowerCase());
  return word > 0 ? word : Number(figure);
};

/**
 * The first years of experience a posting asks for, as "1–3 years" or "2+ years"; null when it names none.
 * Only a figure near the word "experience" counts: "55 years of heritage" is about the company.
 */
export function yearsAsked(text: string | null | undefined): string | null {
  for (const m of (text ?? '').matchAll(YEARS)) {
    const around = (text ?? '').slice(Math.max(0, m.index - 40), m.index + m[0].length + 40);
    if (!/experience/i.test(around)) continue;
    const from = number(m[1] ?? '');
    const to = m[3] ? number(m[3]) : null;
    if (from > 15) continue;
    if (to !== null && to > from) return `${from}\u2013${to} years`;
    return `${from}${m[2] ? '+' : ''} ${from === 1 && !m[2] ? 'year' : 'years'}`;
  }
  return null;
}
