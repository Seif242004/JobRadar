import type { Posting } from '@/api/ingestion';

const DAY = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Africa/Cairo',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
});

const day = (at: Date) => DAY.format(at).replaceAll('-', '');
/** Commas, semicolons, backslashes and line breaks have a meaning in a calendar file. */
const text = (s: string) => s.replace(/[\\;,]/g, (c) => `\\${c}`).replace(/\r?\n/g, '\\n');

/** An all-day event on the last day to apply, with a reminder the morning before. */
export function deadlineEvent(
  p: Pick<Posting, 'id' | 'title' | 'companyName'> & { deadline: string },
  url: string,
  now = new Date(),
): string {
  const start = new Date(p.deadline);
  const title = `Apply: ${[p.title, p.companyName].filter(Boolean).join(', ')}`;
  return [
    'BEGIN:VCALENDAR',
    'VERSION:2.0',
    'PRODID:-//JobRadar//EN',
    'BEGIN:VEVENT',
    `UID:${p.id}@jobradar`,
    `DTSTAMP:${stamp(now)}`,
    `DTSTART;VALUE=DATE:${day(start)}`,
    `DTEND;VALUE=DATE:${day(new Date(start.getTime() + 86_400_000))}`,
    `SUMMARY:${text(title)}`,
    `URL:${url}`,
    'BEGIN:VALARM',
    'ACTION:DISPLAY',
    `DESCRIPTION:${text(title)}`,
    'TRIGGER:-PT14H',
    'END:VALARM',
    'END:VEVENT',
    'END:VCALENDAR',
    '',
  ].join('\r\n');
}

const stamp = (at: Date) => at.toISOString().replace(/[-:]|\.\d+/g, '');

/** An hour for the interview, with a reminder the day before and one an hour before. */
export function interviewEvent(
  a: { id: string; title: string; company?: string | null | undefined; at: string; notes?: string | null },
  url: string,
  now = new Date(),
): string {
  const start = new Date(a.at);
  const title = `Interview: ${[a.title, a.company].filter(Boolean).join(', ')}`;
  const alarm = (before: string) => [
    'BEGIN:VALARM',
    'ACTION:DISPLAY',
    `DESCRIPTION:${text(title)}`,
    `TRIGGER:-${before}`,
    'END:VALARM',
  ];
  return [
    'BEGIN:VCALENDAR',
    'VERSION:2.0',
    'PRODID:-//JobRadar//EN',
    'BEGIN:VEVENT',
    // The same id each time, so a new time moves the event instead of adding a second one.
    `UID:interview-${a.id}@jobradar`,
    `SEQUENCE:${Math.floor(now.getTime() / 1000)}`,
    `DTSTAMP:${stamp(now)}`,
    `DTSTART:${stamp(start)}`,
    `DTEND:${stamp(new Date(start.getTime() + 3_600_000))}`,
    `SUMMARY:${text(title)}`,
    ...(a.notes ? [`DESCRIPTION:${text(a.notes)}`] : []),
    `URL:${url}`,
    ...alarm('P1D'),
    ...alarm('PT1H'),
    'END:VEVENT',
    'END:VCALENDAR',
    '',
  ].join('\r\n');
}

const pageOf = (postingId: string) =>
  new URL(`${import.meta.env.BASE_URL}postings/${postingId}`, window.location.origin).href;

export const addDeadline = (p: Parameters<typeof deadlineEvent>[0]) => {
  handOver(deadlineEvent(p, pageOf(p.id)), 'apply-by.ics');
};

export const addInterview = (a: Parameters<typeof interviewEvent>[0] & { postingId: string }) => {
  handOver(interviewEvent(a, pageOf(a.postingId)), 'interview.ics');
};

/** Hands the event to the phone or computer, which offers to add it to its own calendar. */
function handOver(event: string, name: string) {
  const href = URL.createObjectURL(new Blob([event], { type: 'text/calendar' }));
  const a = document.createElement('a');
  a.href = href;
  a.download = name;
  a.click();
  window.setTimeout(() => {
    URL.revokeObjectURL(href);
  }, 10_000);
}
