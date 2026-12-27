import '@fontsource/cmu-serif/latin-500.css';
import '@fontsource/cmu-serif/latin-500-italic.css';
import '@fontsource/cmu-serif/latin-700.css';
import type { ReactNode } from 'react';
import { resume as resumeText } from '@/i18n/resume';
import { cn } from '@/lib/cn';
import { companyWithTeam, dateRange, filled, isBlank, sectionOrder, type Resume } from './model';

const t = resumeText.preview;

/** Only http(s) and mailto links become links on the page; anything else stays plain text. */
function safeHref(url: string): string | undefined {
  const u = url.trim();
  if (/^mailto:/i.test(u)) return u;
  try {
    const parsed = new URL(/^https?:\/\//i.test(u) ? u : `https://${u}`);
    return parsed.protocol === 'https:' || parsed.protocol === 'http:' ? parsed.href : undefined;
  } catch {
    return undefined;
  }
}

/** A line of a kept-as-written section: its tab stops become even gaps, as on the page. */
function TextLine({ line }: { line: string }) {
  const parts = line.split('\t').filter((p) => p.trim());
  if (parts.length < 2) return <div>{line}</div>;
  return (
    <div className="rp-cols">
      {parts.map((p, i) => (
        <span key={i}>{p}</span>
      ))}
    </div>
  );
}

/**
 * The CV as a page, in the layout of Jake's resume. Only what the CV holds is printed: an empty
 * field leaves no label behind, so the page never shows words that are not the person's own.
 */
export function ResumePreview({ resume, className }: { resume: Resume; className?: string }) {
  const r = resume;
  const heading = (key: string, fallback: string) => {
    return (r.headings[key] ?? '').trim() || fallback;
  };
  const contact: { key: string; node: ReactNode }[] = [
    ...(r.location.trim() ? [{ key: 'loc', node: r.location }] : []),
    ...(r.phone.trim() ? [{ key: 'phone', node: r.phone }] : []),
    ...(r.email.trim()
      ? [{ key: 'email', node: <a href={`mailto:${r.email.trim()}`}>{r.email.trim()}</a> }]
      : []),
    ...r.links
      .filter((l) => l.label.trim() || l.url.trim())
      .map((l, i) => {
        const href = safeHref(l.url || l.label);
        const label = l.label.trim() || l.url.trim();
        return { key: `l${i}`, node: href ? <a href={href}>{label}</a> : label };
      }),
  ];

  const section = (key: string): ReactNode => {
    switch (key) {
      case 'summary':
        return r.summary.trim() ? (
          <section key={key}>
            <h2 className="rp-heading">{heading(key, t.summary)}</h2>
            <div className="rp-text">
              {r.summary.split('\n').map((line, i) => (
                <p key={i}>{line}</p>
              ))}
            </div>
          </section>
        ) : null;
      case 'education':
        return r.education.length > 0 ? (
          <section key={key}>
            <h2 className="rp-heading">{heading(key, t.education)}</h2>
            {r.education.map((e) => (
              <div key={e.id} className="rp-entry">
                <div className="rp-row">
                  <strong>{e.school}</strong>
                  <span>{e.location}</span>
                </div>
                {(e.degree.trim() || e.start.trim() || e.end.trim()) && (
                  <div className="rp-row rp-sub">
                    <span>{e.degree}</span>
                    <span>{dateRange(e.start, e.end)}</span>
                  </div>
                )}
                {e.details.trim() && <div className="rp-sub rp-plain">{e.details}</div>}
              </div>
            ))}
          </section>
        ) : null;
      case 'experience':
        return r.experience.length > 0 ? (
          <section key={key}>
            <h2 className="rp-heading">{heading(key, t.experience)}</h2>
            {r.experience.map((e) => {
              const org = companyWithTeam(e.company, e.team);
              return (
                <div key={e.id} className="rp-entry">
                  <div className="rp-row">
                    <strong>{e.role}</strong>
                    <span>{dateRange(e.start, e.end)}</span>
                  </div>
                  {(org || e.location.trim()) && (
                    <div className="rp-row rp-sub">
                      <span>{org}</span>
                      <span>{e.location}</span>
                    </div>
                  )}
                  {filled(e.bullets).length > 0 && (
                    <ul>
                      {filled(e.bullets).map((b, i) => (
                        <li key={i}>{b}</li>
                      ))}
                    </ul>
                  )}
                </div>
              );
            })}
          </section>
        ) : null;
      case 'projects':
        return r.projects.length > 0 ? (
          <section key={key}>
            <h2 className="rp-heading">{heading(key, t.projects)}</h2>
            {r.projects.map((p) => {
              const href = p.link.trim() ? safeHref(p.link) : undefined;
              const right = [p.kind.trim(), dateRange(p.start, p.end)].filter(Boolean).join(', ');
              return (
                <div key={p.id} className="rp-entry">
                  <div className="rp-row">
                    <span>
                      <strong>{href && p.name.trim() ? <a href={href}>{p.name}</a> : p.name}</strong>
                      {p.tech.trim() && (
                        <>
                          {p.name.trim() ? ' | ' : ''}
                          <em>{p.tech}</em>
                        </>
                      )}
                      {href && !p.name.trim() && <a href={href}>{p.link}</a>}
                    </span>
                    <span>{right}</span>
                  </div>
                  {filled(p.bullets).length > 0 && (
                    <ul>
                      {filled(p.bullets).map((b, i) => (
                        <li key={i}>{b}</li>
                      ))}
                    </ul>
                  )}
                </div>
              );
            })}
          </section>
        ) : null;
      case 'skills':
        return r.skills.length > 0 ? (
          <section key={key}>
            <h2 className="rp-heading">{heading(key, t.skills)}</h2>
            <div className="rp-skills">
              {r.skills
                .filter((s) => s.label.trim() || s.items.trim())
                .map((s) => (
                  <div key={s.id}>
                    {s.label.trim() ? (
                      <>
                        <strong>{s.label}</strong>: {s.items}
                      </>
                    ) : (
                      s.items
                    )}
                  </div>
                ))}
            </div>
          </section>
        ) : null;
      default: {
        const x = r.extra.find((e) => e.id === key);
        if (!x || !(x.heading.trim() || x.text.trim())) return null;
        return (
          <section key={key}>
            {x.heading.trim() && <h2 className="rp-heading">{x.heading}</h2>}
            <div className="rp-text">
              {x.text.split('\n').map((line, i) => (
                <TextLine key={i} line={line} />
              ))}
            </div>
          </section>
        );
      }
    }
  };

  return (
    <div className={cn('resume-sheet', className)}>
      <article className="resume-paper rounded-xs shadow-[0_1px_3px_rgba(0,0,0,0.12)]" aria-label={t.label}>
        {r.name.trim() ? (
          <div className="rp-name">{r.name}</div>
        ) : (
          isBlank(r) && <div className="rp-name rp-placeholder">{t.name}</div>
        )}
        {contact.length > 0 && (
          <div className="rp-contact">
            {contact.map((c) => (
              <span key={c.key}>{c.node}</span>
            ))}
          </div>
        )}
        {sectionOrder(r).map(section)}
      </article>
    </div>
  );
}
