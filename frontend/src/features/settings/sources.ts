/** "wuzzuf:egypt-tech" reads as "Wuzzuf · egypt-tech"; the key stays the source of truth. */
export function sourceName(key: string, companyName?: string | null): string {
  const [type = key, rest] = key.split(':', 2);
  const brand = BRANDS[type] ?? type.charAt(0).toUpperCase() + type.slice(1);
  if (companyName) return `${companyName} · ${brand}`;
  return rest ? `${brand} · ${rest}` : brand;
}

/** The name a student knows a source by: the company, or the job site, without the internal feed name. */
export function plainSourceName(key: string, companyName?: string | null): string {
  if (companyName) return companyName;
  const [type = key] = key.split(':', 1);
  return BRANDS[type] ?? type.charAt(0).toUpperCase() + type.slice(1);
}

const BRANDS: Record<string, string> = {
  'workable-board': 'Workable',
  smartrecruiters: 'SmartRecruiters',
  jsearch: 'Google for Jobs',
  successfactors: 'Career site',
  avature: 'Career site',
  careers: 'Career site',
  oracle: 'Career site',
  mcloud: 'Career site',
  remoteok: 'Remote OK',
  gmail: 'Job alert emails',
  'gmail-alert': 'Job alert emails',
  manual: 'Added by you',
  share: 'Added by you',
};

/** ISO-8601 schedules (PT3H, P1D, PT30M) as "3 hours", "1 day". Anything else is shown as is. */
export function formatSchedule(iso: string): string {
  const m = /^P(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?)?$/.exec(iso);
  if (!m) return iso;
  const [, d, h, min] = m;
  const part = (n: string | undefined, one: string) =>
    n && Number(n) > 0 ? `${n} ${one}${Number(n) === 1 ? '' : 's'}` : null;
  return [part(d, 'day'), part(h, 'hour'), part(min, 'minute')].filter(Boolean).join(' ') || iso;
}

/** The addresses a "no job board" answer names after its colon, for applying by e-mail instead. */
export function emailsIn(detail: string | null | undefined): string[] {
  const tail = detail?.split('addresses for applicants:')[1];
  if (!tail) return [];
  return [...new Set(tail.match(/[\w.+'-]+@[\w-]+(?:\.[\w-]+)+/g) ?? [])].map((a) => a.toLowerCase());
}
