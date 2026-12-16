import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useMemo, useState } from 'react';
import {
  SECTIONS,
  isActive,
  isArchived,
  isDraft,
  profileApi,
  type Bullet,
  type Profile,
  type Section,
} from '@/api/profile';
import { qk } from '@/api/queryKeys';
import { Button, ButtonLink, IconButton } from '@/components/ui/Button';
import { EmptyState } from '@/components/ui/EmptyState';
import { Checkbox, Field, Input, Select, Textarea } from '@/components/ui/Field';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { cn } from '@/lib/cn';
import { messageOf } from '@/lib/http/errors';
import { DraftList } from './DraftList';

const t = en.cv;

/** Applies a change to the cached profile and returns the previous value for rollback. */
function useProfileOptimism() {
  const queryClient = useQueryClient();
  return {
    async apply(change: (p: Profile) => Profile) {
      await queryClient.cancelQueries({ queryKey: qk.profile, exact: true });
      const previous = queryClient.getQueryData<Profile>(qk.profile);
      if (previous) queryClient.setQueryData<Profile>(qk.profile, change(previous));
      return previous;
    },
    rollback(previous: Profile | undefined) {
      if (previous) queryClient.setQueryData(qk.profile, previous);
    },
    settle() {
      void queryClient.invalidateQueries({ queryKey: qk.profile, exact: true });
    },
  };
}

export function BulletsTab({ profile }: { profile: Profile }) {
  const toast = useToast();
  const optimism = useProfileOptimism();
  const [showArchived, setShowArchived] = useState(false);
  const [adding, setAdding] = useState(false);

  const bySection = useMemo(() => {
    const map = new Map<Section, Bullet[]>();
    for (const s of SECTIONS) map.set(s, []);
    for (const b of profile.bullets)
      if (isActive(b) || (showArchived && isArchived(b))) map.get(b.section)?.push(b);
    return map;
  }, [profile.bullets, showArchived]);

  const archive = useMutation({
    mutationFn: (b: Bullet) =>
      isArchived(b) ? profileApi.restoreBullet(b.id) : profileApi.archiveBullet(b.id),
    onMutate: (b) =>
      optimism.apply((p) => ({
        ...p,
        bullets: p.bullets.map((x) =>
          x.id === b.id ? { ...x, status: isArchived(x) ? ('ACTIVE' as const) : ('ARCHIVED' as const) } : x,
        ),
      })),
    onError: (e, _b, previous) => {
      optimism.rollback(previous);
      toast.show(messageOf(e), 'error');
    },
    onSettled: () => optimism.settle(),
  });

  const reorder = useMutation({
    mutationFn: ({ ids }: { section: Section; ids: string[] }) => profileApi.reorderBullets(ids),
    onMutate: ({ section, ids }) =>
      optimism.apply((p) => {
        const others = p.bullets.filter((b) => b.section !== section);
        const ordered = ids
          .map((id) => p.bullets.find((b) => b.id === id))
          .filter((b): b is Bullet => Boolean(b));
        const rest = p.bullets.filter((b) => b.section === section && !ids.includes(b.id));
        return { ...p, bullets: [...others, ...ordered, ...rest] };
      }),
    onError: (e, _v, previous) => {
      optimism.rollback(previous);
      toast.show(messageOf(e), 'error');
    },
    onSettled: () => optimism.settle(),
  });

  const move = (section: Section, index: number, delta: -1 | 1) => {
    const ids = profile.bullets.filter((b) => b.section === section && !isDraft(b)).map((b) => b.id);
    const visible = bySection.get(section) ?? [];
    const from = ids.indexOf(visible[index]?.id ?? '');
    const to = ids.indexOf(visible[index + delta]?.id ?? '');
    if (from < 0 || to < 0) return;
    const a = ids[from];
    const b = ids[to];
    if (a === undefined || b === undefined) return;
    ids[from] = b;
    ids[to] = a;
    reorder.mutate({ section, ids });
  };

  const total = profile.bullets.filter(isActive).length;

  return (
    <div className="flex flex-col gap-8">
      <DraftList />
      <div className="flex flex-wrap items-center justify-between gap-3">
        <Checkbox
          label={t.showArchived}
          checked={showArchived}
          onChange={(e) => {
            setShowArchived(e.target.checked);
          }}
        />
        <div className="flex gap-2">
          <ButtonLink to="/copilot?mode=cv-builder" icon="chat" size="sm">
            {t.buildWithCopilot}
          </ButtonLink>
          <Button
            size="sm"
            variant="primary"
            icon="plus"
            onClick={() => {
              setAdding(true);
            }}
          >
            {t.addBullet}
          </Button>
        </div>
      </div>

      {adding && (
        <NewBulletForm
          onDone={() => {
            setAdding(false);
          }}
        />
      )}

      {total === 0 && !adding && <EmptyState icon="file" body={t.emptyBullets} />}

      {SECTIONS.map((section) => {
        const bullets = bySection.get(section) ?? [];
        if (bullets.length === 0) return null;
        return (
          <section key={section} aria-labelledby={`sec-${section}`} className="flex flex-col gap-2">
            <h2 id={`sec-${section}`} className="text-lg font-semibold">
              {t.sections[section]}{' '}
              <span className="text-base font-normal text-ink-3 tabular">{bullets.length}</span>
            </h2>
            <ul className="flex flex-col divide-y divide-line rounded-lg border border-line bg-surface">
              {bullets.map((b, i) => (
                <BulletRow
                  key={b.id}
                  bullet={b}
                  first={i === 0}
                  last={i === bullets.length - 1}
                  onMove={(delta) => {
                    move(section, i, delta);
                  }}
                  onArchive={() => {
                    archive.mutate(b);
                  }}
                />
              ))}
            </ul>
          </section>
        );
      })}
    </div>
  );
}

function BulletRow({
  bullet,
  first,
  last,
  onMove,
  onArchive,
}: {
  bullet: Bullet;
  first: boolean;
  last: boolean;
  onMove: (delta: -1 | 1) => void;
  onArchive: () => void;
}) {
  const toast = useToast();
  const optimism = useProfileOptimism();
  const [editing, setEditing] = useState(false);
  const [text, setText] = useState(bullet.text);

  const save = useMutation({
    // A full replace without tags/skills/metrics: the server derives them again from the new text.
    mutationFn: () =>
      profileApi.updateBullet(bullet.id, {
        section: bullet.section,
        group: bullet.group ?? null,
        text: text.trim(),
        priority: bullet.priority,
      }),
    onMutate: () =>
      optimism.apply((p) => ({
        ...p,
        bullets: p.bullets.map((x) => (x.id === bullet.id ? { ...x, text: text.trim() } : x)),
      })),
    onSuccess: () => {
      setEditing(false);
    },
    onError: (e, _v, previous) => {
      optimism.rollback(previous);
      toast.show(messageOf(e), 'error');
    },
    onSettled: () => optimism.settle(),
  });

  return (
    <li className={cn('flex items-start gap-3 px-4 py-3', isArchived(bullet) && 'opacity-60')}>
      <div className="min-w-0 flex-1">
        {bullet.group && <p className="text-sm text-ink-3">{bullet.group}</p>}
        {editing ? (
          <form
            className="mt-1 flex flex-col gap-2"
            onSubmit={(e) => {
              e.preventDefault();
              if (text.trim()) save.mutate();
            }}
          >
            <Textarea
              aria-label={t.text}
              value={text}
              rows={3}
              autoFocus
              onChange={(e) => {
                setText(e.target.value);
              }}
              onKeyDown={(e) => {
                if (e.key === 'Escape') {
                  setText(bullet.text);
                  setEditing(false);
                }
              }}
            />
            <div className="flex gap-2">
              <Button
                type="submit"
                size="sm"
                variant="primary"
                loading={save.isPending}
                disabled={!text.trim()}
              >
                {en.app.save}
              </Button>
              <Button
                size="sm"
                variant="ghost"
                onClick={() => {
                  setText(bullet.text);
                  setEditing(false);
                }}
              >
                {en.app.cancel}
              </Button>
            </div>
          </form>
        ) : (
          <p className="text-ink">
            {bullet.text}
            {isArchived(bullet) && <span className="ml-2 text-sm text-ink-3">{t.archived}</span>}
          </p>
        )}
        {!editing && bullet.skills.length > 0 && (
          <p className="mt-1 text-sm text-ink-3">{bullet.skills.join(', ')}</p>
        )}
      </div>
      {!editing && (
        <div className="flex shrink-0 items-center">
          <IconButton icon="arrowUp" size="sm" label={t.moveUp} disabled={first} onClick={() => onMove(-1)} />
          <IconButton
            icon="arrowDown"
            size="sm"
            label={t.moveDown}
            disabled={last}
            onClick={() => onMove(1)}
          />
          {!isArchived(bullet) && (
            <IconButton
              icon="pen"
              size="sm"
              label={en.app.edit}
              onClick={() => {
                setEditing(true);
              }}
            />
          )}
          <IconButton
            icon="archive"
            size="sm"
            label={isArchived(bullet) ? t.unarchive : t.archive}
            onClick={onArchive}
          />
        </div>
      )}
    </li>
  );
}

function NewBulletForm({ onDone }: { onDone: () => void }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [section, setSection] = useState<Section>('EXPERIENCE');
  const [group, setGroup] = useState('');
  const [text, setText] = useState('');
  const add = useMutation({
    mutationFn: () => profileApi.addBullet({ section, group: group.trim() || null, text: text.trim() }),
    onSuccess: (bullet) => {
      queryClient.setQueryData<Profile>(qk.profile, (p) =>
        p ? { ...p, bullets: [...p.bullets, bullet] } : p,
      );
      onDone();
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  return (
    <form
      aria-label={t.newBulletText}
      className="grid gap-4 rounded-lg border border-line-strong bg-surface p-5 sm:grid-cols-2"
      onSubmit={(e) => {
        e.preventDefault();
        if (text.trim()) add.mutate();
      }}
    >
      <Field label={t.section}>
        <Select
          value={section}
          onChange={(e) => {
            setSection(e.target.value as Section);
          }}
        >
          {SECTIONS.map((s) => (
            <option key={s} value={s}>
              {t.sections[s]}
            </option>
          ))}
        </Select>
      </Field>
      <Field label={t.group}>
        <Input
          value={group}
          onChange={(e) => {
            setGroup(e.target.value);
          }}
        />
      </Field>
      <Field label={t.text} className="sm:col-span-2">
        <Textarea
          rows={3}
          value={text}
          autoFocus
          onChange={(e) => {
            setText(e.target.value);
          }}
        />
      </Field>
      <div className="flex gap-2 sm:col-span-2">
        <Button type="submit" variant="primary" loading={add.isPending} disabled={!text.trim()}>
          {t.addBullet}
        </Button>
        <Button variant="ghost" onClick={onDone}>
          {en.app.cancel}
        </Button>
      </div>
    </form>
  );
}
