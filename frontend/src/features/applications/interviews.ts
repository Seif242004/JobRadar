import type { Application } from '@/api/applications';

const OVER: ReadonlySet<string> = new Set(['REJECTED', 'WITHDRAWN', 'GHOSTED']);
const HOUR = 3_600_000;

/** The interview that comes first, one that began within the hour included. */
export function nextInterview(applications: Application[], now = Date.now()): Application | undefined {
  return applications
    .filter((a) => a.interviewAt && !OVER.has(a.status) && Date.parse(a.interviewAt) > now - HOUR)
    .sort((a, b) => Date.parse(a.interviewAt ?? '') - Date.parse(b.interviewAt ?? ''))[0];
}
