import { useFieldWords } from '@/features/onboarding/useFieldWords';
import { useState, type ReactNode } from 'react';
import { Button, IconButton } from '@/components/ui/Button';
import { OverflowMenu } from '@/components/ui/Craft';
import { Field, Input, Textarea } from '@/components/ui/Field';
import { Icon } from '@/components/ui/Icon';
import { Panel } from '@/components/ui/Page';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { resume as resumeText } from '@/i18n/resume';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import {
  dateRange,
  emptyEducation,
  emptyExperience,
  emptyProject,
  emptySkillGroup,
  newId,
  type Education,
  type ExtraSection,
  type Experience,
  type Project,
  type Resume,
  type SkillGroup,
} from './model';
import { loadResume } from './storage';

const t = resumeText;

type Lists = Pick<Resume, 'education' | 'experience' | 'projects' | 'skills'>;
type ListKey = keyof Lists;
const MAKE: Record<ListKey, () => { id: string }> = {
  education: emptyEducation,
  experience: emptyExperience,
  projects: emptyProject,
  skills: emptySkillGroup,
};

/** The CV as a form: contact details, then one collapsible card per school, job, project and skill group. */
export function ResumeEditor({ resume, onChange }: { resume: Resume; onChange: (next: Resume) => void }) {
  const toast = useToast();
  const [open, setOpen] = useState<Set<string>>(() => new Set());

  const set = (patch: Partial<Resume>) => onChange({ ...resume, ...patch });
  const toggle = (id: string) =>
    setOpen((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });

  /** Changes one list. The lists hold different kinds of entry; this only needs their ids. */
  const editList = (base: Resume, key: ListKey, change: (list: { id: string }[]) => { id: string }[]) =>
    ({ ...base, [key]: change(base[key]) }) as Resume;

  const update = (key: ListKey, id: string, patch: Record<string, unknown>) => {
    onChange(editList(resume, key, (list) => list.map((x) => (x.id === id ? { ...x, ...patch } : x))));
  };
  const add = (key: ListKey) => {
    const item = MAKE[key]();
    onChange(editList(resume, key, (list) => [...list, item]));
    setOpen((prev) => new Set(prev).add(item.id));
  };
  const move = (key: ListKey, index: number, by: -1 | 1) => {
    onChange(
      editList(resume, key, (list) => {
        const a = list[index];
        const b = list[index + by];
        if (!a || !b) return list;
        const next = [...list];
        next[index] = b;
        next[index + by] = a;
        return next;
      }),
    );
  };
  const remove = (key: ListKey, index: number) => {
    const removed = resume[key][index];
    if (!removed) return;
    onChange(editList(resume, key, (list) => list.filter((_, i) => i !== index)));
    // Removing is undoable rather than confirmed. Undo puts the entry back into the CV as it is now.
    toast.show(t.removed[key], 'info', {
      action: {
        label: en.app.undo,
        onClick: () => {
          const current = loadResume() ?? resume;
          onChange(
            editList(current, key, (list) => {
              const next = [...list];
              next.splice(Math.min(index, next.length), 0, removed);
              return next;
            }),
          );
        },
      },
    });
  };

  const entryProps = (key: ListKey, item: { id: string }, index: number, count: number) => ({
    open: open.has(item.id),
    onToggle: () => toggle(item.id),
    onUp: index > 0 ? () => move(key, index, -1) : undefined,
    onDown: index < count - 1 ? () => move(key, index, 1) : undefined,
    onRemove: () => remove(key, index),
  });

  return (
    <div className="flex flex-col gap-4">
      <Panel className="p-4 md:p-5" aria-labelledby="cv-contact">
        <h2 id="cv-contact" className="mb-4 text-lg font-semibold">
          {t.sections.contact}
        </h2>
        <div className="grid gap-4 sm:grid-cols-2">
          <Field label={t.fields.name}>
            <Input value={resume.name} autoComplete="name" onChange={(e) => set({ name: e.target.value })} />
          </Field>
          <Field label={t.fields.headline} hint={t.fields.headlineHint}>
            <Input
              value={resume.headline}
              autoComplete="organization-title"
              onChange={(e) => set({ headline: e.target.value })}
            />
          </Field>
          <Field label={t.fields.email}>
            <Input
              type="email"
              value={resume.email}
              autoComplete="email"
              onChange={(e) => set({ email: e.target.value })}
            />
          </Field>
          <Field label={t.fields.phone}>
            <Input
              type="tel"
              value={resume.phone}
              autoComplete="tel"
              onChange={(e) => set({ phone: e.target.value })}
            />
          </Field>
          <Field label={t.fields.location}>
            <Input value={resume.location} onChange={(e) => set({ location: e.target.value })} />
          </Field>
        </div>
        <div className="mt-4 flex flex-col gap-3">
          {resume.links.map((link, i) => (
            <div key={i} className="grid grid-cols-[1fr_auto] items-end gap-2 sm:grid-cols-[1fr_1fr_auto]">
              <Field label={t.fields.linkLabel} className="col-span-1">
                <Input
                  value={link.label}
                  placeholder="linkedin.com/in/you"
                  onChange={(e) =>
                    set({
                      links: resume.links.map((l, j) => (j === i ? { ...l, label: e.target.value } : l)),
                    })
                  }
                />
              </Field>
              <Field label={t.fields.linkUrl} className="order-3 col-span-2 sm:order-none sm:col-span-1">
                <Input
                  type="url"
                  inputMode="url"
                  value={link.url}
                  placeholder="https://"
                  onChange={(e) =>
                    set({ links: resume.links.map((l, j) => (j === i ? { ...l, url: e.target.value } : l)) })
                  }
                />
              </Field>
              <IconButton
                icon="trash"
                label={t.removeLink}
                onClick={() => set({ links: resume.links.filter((_, j) => j !== i) })}
              />
            </div>
          ))}
          <div>
            <Button
              size="sm"
              variant="ghost"
              icon="plus"
              onClick={() => set({ links: [...resume.links, { label: '', url: '' }] })}
            >
              {t.add.link}
            </Button>
          </div>
        </div>
      </Panel>

      <Panel className="p-4 md:p-5" aria-labelledby="cv-summary">
        <h2 id="cv-summary" className="mb-1 text-lg font-semibold">
          {resume.headings.summary ?? t.sections.summary}
        </h2>
        <p className="mb-3 text-sm text-ink-3">{t.fields.summaryHint}</p>
        <Textarea
          rows={4}
          aria-labelledby="cv-summary"
          value={resume.summary}
          onChange={(e) => set({ summary: e.target.value })}
        />
      </Panel>

      <ListPanel
        title={resume.headings.education ?? t.sections.education}
        addLabel={t.add.education}
        onAdd={() => add('education')}
        empty={resume.education.length === 0}
      >
        {resume.education.map((e, i) => (
          <Entry
            key={e.id}
            title={e.school || t.untitled.education}
            meta={[e.degree, dateRange(e.start, e.end)]}
            {...entryProps('education', e, i, resume.education.length)}
          >
            <EducationFields value={e} onChange={(p) => update('education', e.id, p)} />
          </Entry>
        ))}
      </ListPanel>

      <ListPanel
        title={resume.headings.experience ?? t.sections.experience}
        addLabel={t.add.experience}
        onAdd={() => add('experience')}
        empty={resume.experience.length === 0}
      >
        {resume.experience.map((e, i) => (
          <Entry
            key={e.id}
            title={e.role || t.untitled.experience}
            meta={[e.company, e.team, dateRange(e.start, e.end)]}
            {...entryProps('experience', e, i, resume.experience.length)}
          >
            <ExperienceFields value={e} onChange={(p) => update('experience', e.id, p)} />
          </Entry>
        ))}
      </ListPanel>

      <ListPanel
        title={resume.headings.projects ?? t.sections.projects}
        addLabel={t.add.projects}
        onAdd={() => add('projects')}
        empty={resume.projects.length === 0}
      >
        {resume.projects.map((p, i) => (
          <Entry
            key={p.id}
            title={p.name || t.untitled.projects}
            meta={[p.tech, p.kind, dateRange(p.start, p.end)]}
            {...entryProps('projects', p, i, resume.projects.length)}
          >
            <ProjectFields value={p} onChange={(patch) => update('projects', p.id, patch)} />
          </Entry>
        ))}
      </ListPanel>

      <ListPanel
        title={resume.headings.skills ?? t.sections.skills}
        addLabel={t.add.skills}
        onAdd={() => add('skills')}
        empty={resume.skills.length === 0}
      >
        {resume.skills.map((s, i) => (
          <Entry
            key={s.id}
            title={s.label || t.untitled.skills}
            meta={[s.items]}
            {...entryProps('skills', s, i, resume.skills.length)}
          >
            <SkillFields value={s} onChange={(p) => update('skills', s.id, p)} />
          </Entry>
        ))}
      </ListPanel>

      <ExtraSections
        value={resume.extra}
        onChange={(extra) =>
          set({
            extra,
            order: resume.order.filter(
              (k) => !resume.extra.some((x) => x.id === k) || extra.some((x) => x.id === k),
            ),
          })
        }
      />
    </div>
  );
}

/** Sections JobRadar has no form for, such as Languages or Awards: a title and the words as written. */
function ExtraSections({
  value,
  onChange,
}: {
  value: ExtraSection[];
  onChange: (next: ExtraSection[]) => void;
}) {
  const edit = (id: string, patch: Partial<ExtraSection>) =>
    onChange(value.map((x) => (x.id === id ? { ...x, ...patch } : x)));
  return (
    <Panel className="overflow-hidden">
      <div className="flex items-center justify-between gap-3 px-4 py-3 md:px-5">
        <h2 className="text-lg font-semibold">{t.sections.other}</h2>
        <Button
          size="sm"
          icon="plus"
          onClick={() => onChange([...value, { id: newId('sec'), heading: '', text: '' }])}
        >
          {t.add.other}
        </Button>
      </div>
      {value.length === 0 ? (
        <p className="border-t border-line px-4 py-4 text-sm text-ink-3 md:px-5">{t.otherHint}</p>
      ) : (
        <ul className="divide-y divide-line border-t border-line">
          {value.map((x) => (
            <li key={x.id} className="flex flex-col gap-3 px-4 py-4 md:px-5">
              <div className="flex items-end gap-2">
                <Field label={t.fields.sectionTitle} className="min-w-0 flex-1">
                  <Input
                    value={x.heading}
                    placeholder="Languages"
                    onChange={(e) => edit(x.id, { heading: e.target.value })}
                  />
                </Field>
                <IconButton
                  icon="trash"
                  label={t.remove}
                  onClick={() => onChange(value.filter((y) => y.id !== x.id))}
                />
              </div>
              <Field label={t.fields.sectionText} hint={t.fields.sectionTextHint}>
                <Textarea rows={3} value={x.text} onChange={(e) => edit(x.id, { text: e.target.value })} />
              </Field>
            </li>
          ))}
        </ul>
      )}
    </Panel>
  );
}

function ListPanel({
  title,
  addLabel,
  onAdd,
  empty,
  children,
}: {
  title: string;
  addLabel: string;
  onAdd: () => void;
  empty: boolean;
  children: ReactNode;
}) {
  return (
    <Panel className="overflow-hidden">
      <div className="flex items-center justify-between gap-3 px-4 py-3 md:px-5">
        <h2 className="text-lg font-semibold">{title}</h2>
        <Button size="sm" icon="plus" onClick={onAdd}>
          {addLabel}
        </Button>
      </div>
      {empty ? (
        <p className="border-t border-line px-4 py-4 text-sm text-ink-3 md:px-5">{t.nothing}</p>
      ) : (
        <ul className="divide-y divide-line border-t border-line">{children}</ul>
      )}
    </Panel>
  );
}

function Entry({
  title,
  meta,
  open,
  onToggle,
  onUp,
  onDown,
  onRemove,
  children,
}: {
  title: string;
  meta: string[];
  open: boolean;
  onToggle: () => void;
  onUp: (() => void) | undefined;
  onDown: (() => void) | undefined;
  onRemove: () => void;
  children: ReactNode;
}) {
  const sub = meta
    .map((m) => m.trim())
    .filter(Boolean)
    .join(' · ');
  return (
    <li>
      <div className="flex items-center gap-1 pr-2">
        <button
          type="button"
          aria-expanded={open}
          onClick={onToggle}
          className="flex min-h-14 min-w-0 flex-1 items-center gap-3 px-4 py-2 text-left hover:bg-raised md:px-5"
        >
          <Icon
            name="chevronRight"
            size={16}
            className={cn(
              'shrink-0 text-ink-3 transition-transform duration-[var(--duration-fast)]',
              open && 'rotate-90',
            )}
          />
          <span className="min-w-0">
            <span className="line-clamp-2 font-medium">
              <span className="sr-only">{t.edit} </span>
              {title}
            </span>
            {sub && <span className="block truncate text-sm text-ink-3">{sub}</span>}
          </span>
        </button>
        {/* In one menu, so a phone shows the whole name of the role instead of three small buttons. */}
        <OverflowMenu
          quiet
          label={fmt(t.moreFor, { name: title })}
          items={[
            ...(onUp ? [{ id: 'up', label: t.moveUp, icon: 'arrowUp' as const, onSelect: onUp }] : []),
            ...(onDown
              ? [{ id: 'down', label: t.moveDown, icon: 'arrowDown' as const, onSelect: onDown }]
              : []),
            { id: 'remove', label: t.remove, icon: 'trash', onSelect: onRemove, tone: 'danger' },
          ]}
        >
          <span aria-hidden className="text-lg leading-none">
            ⋯
          </span>
        </OverflowMenu>
      </div>
      {open && (
        <div className="flex flex-col gap-4 border-t border-line bg-canvas/40 px-4 py-4 md:px-5">
          {children}
        </div>
      )}
    </li>
  );
}

function Dates({
  start,
  end,
  onChange,
}: {
  start: string;
  end: string;
  onChange: (p: { start?: string; end?: string }) => void;
}) {
  return (
    <div className="grid grid-cols-2 gap-4">
      <Field label={t.fields.start}>
        <Input value={start} placeholder="Jun 2026" onChange={(e) => onChange({ start: e.target.value })} />
      </Field>
      <Field label={t.fields.end} hint={t.fields.endHint}>
        <Input value={end} placeholder="Present" onChange={(e) => onChange({ end: e.target.value })} />
      </Field>
    </div>
  );
}

function EducationFields({
  value,
  onChange,
}: {
  value: Education;
  onChange: (p: Partial<Education>) => void;
}) {
  return (
    <>
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label={t.fields.school}>
          <Input value={value.school} onChange={(e) => onChange({ school: e.target.value })} />
        </Field>
        <Field label={t.fields.place}>
          <Input value={value.location} onChange={(e) => onChange({ location: e.target.value })} />
        </Field>
      </div>
      <Field label={t.fields.degree}>
        <Input value={value.degree} onChange={(e) => onChange({ degree: e.target.value })} />
      </Field>
      <Dates start={value.start} end={value.end} onChange={onChange} />
      <Field label={t.fields.details} hint={t.fields.detailsHint}>
        <Textarea rows={2} value={value.details} onChange={(e) => onChange({ details: e.target.value })} />
      </Field>
    </>
  );
}

function ExperienceFields({
  value,
  onChange,
}: {
  value: Experience;
  onChange: (p: Partial<Experience>) => void;
}) {
  return (
    <>
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label={t.fields.role}>
          <Input value={value.role} onChange={(e) => onChange({ role: e.target.value })} />
        </Field>
        <Field label={t.fields.company}>
          <Input value={value.company} onChange={(e) => onChange({ company: e.target.value })} />
        </Field>
      </div>
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label={t.fields.team}>
          <Input value={value.team} onChange={(e) => onChange({ team: e.target.value })} />
        </Field>
        <Field label={t.fields.place}>
          <Input value={value.location} onChange={(e) => onChange({ location: e.target.value })} />
        </Field>
      </div>
      <Dates start={value.start} end={value.end} onChange={onChange} />
      <Bullets value={value.bullets} onChange={(bullets) => onChange({ bullets })} />
    </>
  );
}

function ProjectFields({ value, onChange }: { value: Project; onChange: (p: Partial<Project>) => void }) {
  const words = useFieldWords();
  return (
    <>
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label={t.fields.projectName}>
          <Input value={value.name} onChange={(e) => onChange({ name: e.target.value })} />
        </Field>
        <Field label={words.projectTools}>
          <Input
            value={value.tech}
            placeholder={words.toolsExample}
            onChange={(e) => onChange({ tech: e.target.value })}
          />
        </Field>
      </div>
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label={t.fields.link}>
          <Input
            type="url"
            inputMode="url"
            value={value.link}
            placeholder="https://"
            onChange={(e) => onChange({ link: e.target.value })}
          />
        </Field>
        <Field label={t.fields.kind}>
          <Input
            value={value.kind}
            placeholder="Personal project"
            onChange={(e) => onChange({ kind: e.target.value })}
          />
        </Field>
      </div>
      <Dates start={value.start} end={value.end} onChange={onChange} />
      <Bullets value={value.bullets} onChange={(bullets) => onChange({ bullets })} />
    </>
  );
}

function SkillFields({ value, onChange }: { value: SkillGroup; onChange: (p: Partial<SkillGroup>) => void }) {
  const words = useFieldWords();
  return (
    <div className="grid gap-4 sm:grid-cols-[12rem_1fr]">
      <Field label={t.fields.skillLabel}>
        <Input
          value={value.label}
          placeholder={words.skillGroup}
          onChange={(e) => onChange({ label: e.target.value })}
        />
      </Field>
      <Field label={t.fields.skillItems}>
        <Input
          value={value.items}
          placeholder={words.skillsExample}
          onChange={(e) => onChange({ items: e.target.value })}
        />
      </Field>
    </div>
  );
}

/** One box per bullet, with a live length count, so a long line shows before it wraps on the page. */
function Bullets({ value, onChange }: { value: string[]; onChange: (next: string[]) => void }) {
  return (
    <fieldset className="flex flex-col gap-3">
      <legend className="text-sm font-medium">{t.fields.bullets}</legend>
      <p className="-mt-1 text-sm text-ink-3">{t.fields.bulletsHint}</p>
      {value.map((bullet, i) => {
        const long = bullet.trim().length > 200;
        return (
          <div key={i} className="flex items-start gap-2">
            <div className="flex min-w-0 flex-1 flex-col gap-1">
              <Textarea
                rows={2}
                aria-label={fmt(t.fields.bullet, { n: i + 1 })}
                value={bullet}
                onChange={(e) => onChange(value.map((b, j) => (j === i ? e.target.value : b)))}
                className="min-h-16"
              />
              {bullet.trim().length > 0 && (
                <span className={cn('text-xs', long ? 'text-warm' : 'text-ink-3')} aria-live="polite">
                  {fmt(long ? t.tooLong : t.chars, { n: bullet.trim().length })}
                </span>
              )}
            </div>
            <IconButton
              icon="x"
              size="sm"
              label={t.removeBullet}
              className="mt-1"
              onClick={() => onChange(value.filter((_, j) => j !== i))}
            />
          </div>
        );
      })}
      <div>
        <Button size="sm" variant="ghost" icon="plus" onClick={() => onChange([...value, ''])}>
          {t.add.bullet}
        </Button>
      </div>
    </fieldset>
  );
}
