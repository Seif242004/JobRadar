import '@fontsource/cmu-serif/latin-500.css';
import '@fontsource/cmu-serif/latin-500-italic.css';
import '@fontsource/cmu-serif/latin-700.css';
import type { ReactNode } from 'react';
import { en } from '@/i18n/en';
import { cn } from '@/lib/cn';
import { dateRange, filled, type Resume } from './model';

const t = en.resume.preview;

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

/** Shows grey sample words where a field is still empty, so the layout reads while you type. */
function Or({ value, fallback }: { value: string; fallback: string }) {
  return value.trim() ? <>{value}</> : <span className="rp-placeholder">{fallback}</span>;
}

/** The CV as a page, in the layout of Jake's resume. */
export function ResumePreview({ resume, className }: { resume: Resume; className?: string }) {
  const r = resume;
  const contact: { key: string; node: ReactNode }[] = [
    ...(r.phone.trim() ? [{ key: 'phone', node: r.phone }] : []),
    ...(r.email.trim()
      ? [{ key: 'email', node: <a href={`mailto:${r.email.trim()}`}>{r.email.trim()}</a> }]
      : []),
    ...(r.location.trim() ? [{ key: 'loc', node: r.location }] : []),
    ...r.links
      .filter((l) => l.label.trim() || l.url.trim())
      .map((l, i) => {
        const href = safeHref(l.url || l.label);
        const label = l.label.trim() || l.url.trim();
        return { key: `l${i}`, node: href ? <a href={href}>{label}</a> : label };
      }),
  ];

  return (
    <div className={cn('resume-sheet', className)}>
      <article className="resume-paper rounded-xs shadow-[0_1px_3px_rgba(0,0,0,0.12)]" aria-label={t.label}>
        <div className="rp-name">
          <Or value={r.name} fallback={t.name} />
        </div>
        <div className="rp-contact">
          {contact.length ? (
            contact.map((c) => <span key={c.key}>{c.node}</span>)
          ) : (
            <span className="rp-placeholder">{t.contact}</span>
          )}
        </div>

        {r.education.length > 0 && (
          <section>
            <h2 className="rp-heading">{t.education}</h2>
            {r.education.map((e) => (
              <div key={e.id} className="rp-entry">
                <div className="rp-row">
                  <strong>
                    <Or value={e.school} fallback={t.school} />
                  </strong>
                  <span>{e.location}</span>
                </div>
                <div className="rp-row rp-sub">
                  <span>
                    <Or value={e.degree} fallback={t.degree} />
                  </span>
                  <span>{dateRange(e.start, e.end)}</span>
                </div>
                {e.details.trim() && (
                  <div className="rp-sub" style={{ fontStyle: 'normal' }}>
                    {e.details}
                  </div>
                )}
              </div>
            ))}
          </section>
        )}

        {r.experience.length > 0 && (
          <section>
            <h2 className="rp-heading">{t.experience}</h2>
            {r.experience.map((e) => (
              <div key={e.id} className="rp-entry">
                <div className="rp-row">
                  <strong>
                    <Or value={e.role} fallback={t.role} />
                  </strong>
                  <span>{dateRange(e.start, e.end)}</span>
                </div>
                <div className="rp-row rp-sub">
                  <span>
                    <Or value={e.company} fallback={t.company} />
                  </span>
                  <span>{e.location}</span>
                </div>
                {filled(e.bullets).length > 0 && (
                  <ul>
                    {filled(e.bullets).map((b, i) => (
                      <li key={i}>{b}</li>
                    ))}
                  </ul>
                )}
              </div>
            ))}
          </section>
        )}

        {r.projects.length > 0 && (
          <section>
            <h2 className="rp-heading">{t.projects}</h2>
            {r.projects.map((p) => {
              const href = p.link.trim() ? safeHref(p.link) : undefined;
              return (
                <div key={p.id} className="rp-entry">
                  <div className="rp-row">
                    <span>
                      <strong>
                        {href ? (
                          <a href={href}>{p.name || t.project}</a>
                        ) : (
                          <Or value={p.name} fallback={t.project} />
                        )}
                      </strong>
                      {p.tech.trim() && (
                        <>
                          {' | '}
                          <em>{p.tech}</em>
                        </>
                      )}
                    </span>
                    <span>{dateRange(p.start, p.end)}</span>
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
        )}

        {r.skills.length > 0 && (
          <section>
            <h2 className="rp-heading">{t.skills}</h2>
            <div className="rp-skills">
              {r.skills.map((s) => (
                <div key={s.id}>
                  <strong>
                    <Or value={s.label} fallback={t.skillLabel} />
                  </strong>
                  : {s.items}
                </div>
              ))}
            </div>
          </section>
        )}
      </article>
    </div>
  );
}
