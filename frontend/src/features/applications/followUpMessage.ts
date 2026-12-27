import type { EmailDraft } from '@/features/coldEmail/draft';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { formatDate } from '@/lib/time';

const t = en.applications.followUpMessage;

export interface FollowUpAbout {
  title: string;
  company?: string | null | undefined;
  sentAt?: string | null | undefined;
}

/** A follow-up a person can send as it is: which role, since when, and that they are still interested. */
export function followUpMessage(about: FollowUpAbout, name: string): EmailDraft {
  const { title } = about;
  const company = about.company?.trim();
  return {
    subject: fmt(t.subjectText, { title }),
    body: [
      company ? fmt(t.hi, { company }) : t.hiAnyone,
      about.sentAt
        ? fmt(t.applied, { title, date: formatDate(about.sentAt) })
        : fmt(t.appliedNoDate, { title }),
      t.offer,
      [t.bye, name.trim()].filter(Boolean).join('\n'),
    ].join('\n\n'),
  };
}
