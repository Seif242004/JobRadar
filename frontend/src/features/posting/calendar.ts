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
    `DTSTAMP:${now.toISOString().replace(/[-:]|\.\d+/g, '')}`,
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

/** Hands the event to the phone or computer, which offers to add it to its own calendar. */
export function addDeadline(p: Parameters<typeof deadlineEvent>[0]) {
  const page = new URL(`${import.meta.env.BASE_URL}postings/${p.id}`, window.location.origin).href;
  const href = URL.createObjectURL(new Blob([deadlineEvent(p, page)], { type: 'text/calendar' }));
  const a = document.createElement('a');
  a.href = href;
  a.download = 'apply-by.ics';
  a.click();
  window.setTimeout(() => {
    URL.revokeObjectURL(href);
  }, 10_000);
}
