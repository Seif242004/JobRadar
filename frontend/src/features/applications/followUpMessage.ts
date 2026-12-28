import type { EmailDraft } from '@/features/coldEmail/draft';
import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { formatDate } from '@/lib/time';

const t = en.applications.followUpMessage;

/** What a message is for, beyond asking where an application stands. */
export type MessageKind = keyof typeof t.kinds;

export interface FollowUpAbout {
  /** Left out for the follow-up while no answer has come. */
  kind?: MessageKind | undefined;
  title: string;
  company?: string | null | undefined;
  sentAt?: string | null | undefined;
}

/** A follow-up a person can send as it is: which role, since when, and that they are still interested. */
export function followUpMessage(about: FollowUpAbout, name: string): EmailDraft {
  const { title } = about;
  const company = about.company?.trim();
  const hello = company ? fmt(t.hi, { company }) : t.hiAnyone;
  const bye = [t.bye, name.trim()].filter(Boolean).join('\n');
  if (about.kind) {
    const k = t.kinds[about.kind];
    return {
      subject: fmt(k.subject, { title }),
      body: [hello, ...k.lines.map((l) => fmt(l, { title })), bye].join('\n\n'),
    };
  }
  return {
    subject: fmt(t.subjectText, { title }),
    body: [
      hello,
      about.sentAt
        ? fmt(t.applied, { title, date: formatDate(about.sentAt) })
        : fmt(t.appliedNoDate, { title }),
      t.offer,
      bye,
    ].join('\n\n'),
  };
}
