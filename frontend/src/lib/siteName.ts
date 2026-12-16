/** Hosts people recognise by the board's name rather than the address. */
const KNOWN: [RegExp, string][] = [
  [/(^|\.)linkedin\.com$/, 'LinkedIn'],
  [/(^|\.)wuzzuf\.net$/, 'Wuzzuf'],
  [/(^|\.)bayt\.com$/, 'Bayt'],
  [/(^|\.)greenhouse\.io$/, 'Greenhouse'],
  [/(^|\.)lever\.co$/, 'Lever'],
  [/(^|\.)ashbyhq\.com$/, 'Ashby'],
  [/(^|\.)workable\.com$/, 'Workable'],
  [/(^|\.)smartrecruiters\.com$/, 'SmartRecruiters'],
  [/(^|\.)myworkdayjobs\.com$/, 'Workday'],
  [/(^|\.)forms\.gle$|^docs\.google\.com$/, 'Google Forms'],
  [/(^|\.)indeed\.com$/, 'Indeed'],
];

/**
 * A short name for the site an apply link goes to: "LinkedIn", "Greenhouse", or the host without
 * "www." for a company's own careers page. Null when the link is not a web address.
 */
export function siteName(url: string | null | undefined): string | null {
  if (!url) return null;
  let host: string;
  try {
    const parsed = new URL(url);
    if (parsed.protocol !== 'https:' && parsed.protocol !== 'http:') return null;
    host = parsed.hostname.toLowerCase();
  } catch {
    return null;
  }
  for (const [pattern, name] of KNOWN) if (pattern.test(host)) return name;
  return host.replace(/^www\./, '');
}
