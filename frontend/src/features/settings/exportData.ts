import { applicationsApi, type Application } from '@/api/applications';
import { identityApi } from '@/api/identity';
import { matchingApi } from '@/api/matching';
import { notificationsApi } from '@/api/notifications';
import { profileApi } from '@/api/profile';
import { listVersions } from '@/features/resume/library';
import { localInput } from '@/lib/time';

/**
 * Everything JobRadar holds about the person, in one readable file: the account, profile and
 * preferences, saved jobs, applications and alert settings from the server, and the CVs kept in this
 * browser. One request after another, because the server is small.
 */
export async function collectMyData() {
  const account = await identityApi.me();
  const profile = await profileApi.get();
  const applications = await applicationsApi.listAll();
  const saved = await matchingApi.list({ saved: true, limit: 100 }, null);
  const alerts = await notificationsApi.preferences();
  // The address of a browser alert is a key that lets anyone holding it send alerts, so it stays out.
  const channels = (await notificationsApi.channels()).filter((c) => c.kind !== 'WEB_PUSH');
  return {
    exportedAt: new Date().toISOString(),
    account,
    profile,
    savedJobs: saved.items,
    applications: applications.items,
    alerts,
    channels: channels.map(({ kind, target, enabled }) => ({ kind, target, enabled })),
    cvsInThisBrowser: listVersions().map(({ name, kind, resume }) => ({ name, kind, resume })),
  };
}

const COLUMNS: [string, (a: Application) => string | null | undefined][] = [
  ['Job', (a) => a.postingTitle],
  ['Company', (a) => a.companyName],
  ['Status', (a) => a.status],
  ['Applied by', (a) => a.channel],
  ['Sent', (a) => a.sentAt?.slice(0, 10)],
  ['Interview', (a) => (a.interviewAt ? localInput(a.interviewAt).replace('T', ' ') : null)],
  ['Added', (a) => a.createdAt.slice(0, 10)],
  ['Last change', (a) => a.updatedAt?.slice(0, 10)],
  ['Link', (a) => a.applyUrl],
  ['Cover note', (a) => a.coverNote],
  ['Your notes', (a) => a.notes],
];

/** Quotes every cell, and keeps a spreadsheet from running one that starts like a formula. */
function cell(value: string | null | undefined): string {
  const text = value ?? '';
  const safe = /^[=+\-@\t\r]/.test(text) ? `'${text}` : text;
  return `"${safe.replaceAll('"', '""')}"`;
}

/** The applications as a table a spreadsheet opens; the mark at the start keeps Arabic readable in Excel. */
export function applicationsCsv(items: Application[]): string {
  const rows = [
    COLUMNS.map(([name]) => cell(name)),
    ...items.map((a) => COLUMNS.map(([, of]) => cell(of(a)))),
  ];
  return `\uFEFF${rows.map((r) => r.join(',')).join('\r\n')}\r\n`;
}

export function saveFile(name: string, text: string, type: string) {
  const url = URL.createObjectURL(new Blob([text], { type: `${type};charset=utf-8` }));
  const a = document.createElement('a');
  a.href = url;
  a.download = name;
  a.click();
  setTimeout(() => {
    URL.revokeObjectURL(url);
  }, 10_000);
}
