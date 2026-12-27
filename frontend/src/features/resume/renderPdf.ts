import { useQuery } from '@tanstack/react-query';
import { tailoringApi, type CvRenderRequest, type CvRenderSection } from '@/api/tailoring';
import { resume as resumeText } from '@/i18n/resume';
import { companyWithTeam, dateRange, filled, sectionOrder, type Resume } from './model';

const t = resumeText.preview;

/** The server's limits on /cv-render, so a long CV is trimmed here and never refused there. */
const LIMIT = {
  name: 200,
  contacts: 12,
  contact: 300,
  url: 500,
  sections: 16,
  title: 120,
  entries: 30,
  entryTitle: 300,
  dates: 100,
  subtitle: 300,
  bullets: 15,
  bullet: 800,
  rows: 40,
  row: 600,
  lines: 40,
  line: 2000,
  filename: 200,
} as const;

const cut = (s: string, n: number) => s.trim().slice(0, n);
const some = <T>(xs: T[], n: number) => xs.slice(0, n);
const joined = (...parts: string[]) =>
  parts
    .map((p) => p.trim())
    .filter(Boolean)
    .join(' · ');

/** A link as the page should open it: http(s) or mailto, with https added to a bare address. */
function linkOf(url: string): string | undefined {
  const u = url.trim();
  if (!u) return undefined;
  if (/^mailto:/i.test(u) || /^https?:\/\//i.test(u)) return u.slice(0, LIMIT.url);
  if (/^[\w.-]+\.[a-z]{2,}(\/\S*)?$/i.test(u)) return `https://${u}`.slice(0, LIMIT.url);
  return undefined;
}

/** "Seif Tamer - Acme.pdf": letters a file system accepts, ending in .pdf. */
export function cvFileName(...parts: (string | null | undefined)[]): string {
  const base = parts
    .map((p) => (p ?? '').trim())
    .filter(Boolean)
    .join(' - ')
    .replace(/[\\/:*?"<>|\p{Cc}]+/gu, ' ')
    .replace(/\s+/g, ' ')
    .trim()
    .slice(0, 90);
  return `${base || 'CV'}.pdf`;
}

/**
 * The CV as the sections the server draws: the same content and order as the preview, so the PDF
 * matches what the person saw. Nothing is added; empty parts are left out.
 */
export function toRenderRequest(r: Resume, filename?: string): CvRenderRequest {
  const heading = (key: string, fallback: string) =>
    cut((r.headings[key] ?? '').trim() || fallback, LIMIT.title);
  const contacts: CvRenderRequest['contacts'] = [];
  if (r.location.trim()) contacts.push({ text: cut(r.location, LIMIT.contact) });
  if (r.phone.trim()) contacts.push({ text: cut(r.phone, LIMIT.contact) });
  if (r.email.trim())
    contacts.push({ text: cut(r.email, LIMIT.contact), url: `mailto:${cut(r.email, LIMIT.contact)}` });
  for (const l of r.links) {
    const text = l.label.trim() || l.url.trim();
    if (!text) continue;
    contacts.push({ text: cut(text, LIMIT.contact), url: linkOf(l.url || l.label) });
  }

  const bullets = (xs: string[]) => some(filled(xs), LIMIT.bullets).map((b) => cut(b, LIMIT.bullet));
  const sections: CvRenderSection[] = [];
  for (const key of sectionOrder(r)) {
    switch (key) {
      case 'summary': {
        const lines = r.summary.split('\n').filter((l) => l.trim());
        if (lines.length > 0)
          sections.push({
            kind: 'lines',
            title: heading(key, t.summary),
            lines: some(lines, LIMIT.lines).map((l) => cut(l, LIMIT.line)),
          });
        break;
      }
      case 'education':
        if (r.education.length > 0)
          sections.push({
            kind: 'entries',
            title: heading(key, t.education),
            entries: some(r.education, LIMIT.entries).map((e) => ({
              title: cut(e.school, LIMIT.entryTitle),
              dates: cut(dateRange(e.start, e.end), LIMIT.dates),
              subtitle: cut(joined(e.degree, e.location), LIMIT.subtitle),
              bullets: e.details.trim() ? [cut(e.details, LIMIT.bullet)] : [],
            })),
          });
        break;
      case 'experience':
        if (r.experience.length > 0)
          sections.push({
            kind: 'entries',
            title: heading(key, t.experience),
            entries: some(r.experience, LIMIT.entries).map((e) => ({
              title: cut(e.role, LIMIT.entryTitle),
              dates: cut(dateRange(e.start, e.end), LIMIT.dates),
              subtitle: cut(joined(companyWithTeam(e.company, e.team), e.location), LIMIT.subtitle),
              bullets: bullets(e.bullets),
            })),
          });
        break;
      case 'projects':
        if (r.projects.length > 0)
          sections.push({
            kind: 'entries',
            title: heading(key, t.projects),
            entries: some(r.projects, LIMIT.entries).map((p) => ({
              title: cut(
                [p.name.trim() || p.link.trim(), p.tech.trim()].filter(Boolean).join(' | '),
                LIMIT.entryTitle,
              ),
              dates: cut([p.kind.trim(), dateRange(p.start, p.end)].filter(Boolean).join(', '), LIMIT.dates),
              bullets: bullets(p.bullets),
            })),
          });
        break;
      case 'skills': {
        const rows = r.skills
          .filter((s) => s.label.trim() || s.items.trim())
          .map((s) => (s.label.trim() ? `${s.label.trim()}: ${s.items.trim()}` : s.items.trim()));
        if (rows.length > 0)
          sections.push({
            kind: 'skills',
            title: heading(key, t.skills),
            rows: some(rows, LIMIT.rows).map((row) => cut(row, LIMIT.row)),
          });
        break;
      }
      default: {
        const x = r.extra.find((e) => e.id === key);
        if (!x) break;
        // Tab stops line up columns on the page; in one line they read best as separate parts.
        const lines = x.text
          .split('\n')
          .map((l) => joined(...l.split('\t')))
          .filter(Boolean);
        if (lines.length > 0 || x.heading.trim())
          sections.push({
            kind: 'lines',
            title: cut(x.heading, LIMIT.title),
            lines: some(lines, LIMIT.lines).map((l) => cut(l, LIMIT.line)),
          });
      }
    }
  }

  return {
    name: cut(r.name, LIMIT.name),
    contacts: some(contacts, LIMIT.contacts),
    sections: some(sections, LIMIT.sections),
    ...(filename ? { filename: filename.slice(0, LIMIT.filename) } : {}),
  };
}

/** Renders a CV the browser holds. Ready before the tap, so the share sheet opens inside it. */
export function useRenderedPdf(resume: Resume | null | undefined, filename: string) {
  const body = resume ? toRenderRequest(resume, filename) : null;
  return useQuery({
    queryKey: ['cv-render', JSON.stringify(body)],
    queryFn: ({ signal }) =>
      body ? tailoringApi.renderPdf(body, signal) : Promise.reject(new Error('no CV to draw')),
    enabled: body !== null,
    staleTime: Infinity,
    gcTime: 5 * 60_000,
    retry: 1,
  });
}
