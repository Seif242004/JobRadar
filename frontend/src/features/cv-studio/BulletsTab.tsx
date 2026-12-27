import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useId, useMemo, useState } from 'react';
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
import { OverflowMenu } from '@/components/ui/Craft';
import { EmptyState } from '@/components/ui/EmptyState';
import { Checkbox, Field, Input, Select, Textarea } from '@/components/ui/Field';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { cv as cvText } from '@/i18n/cv';
import { cn } from '@/lib/cn';
import { byRole } from './byRole';
import { messageOf } from '@/lib/http/errors';
import { DraftList } from './DraftList';

const t = cvText;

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

  /** Up and down stay inside one role: the order of its bullets on the CV. */
  const move = (section: Section, among: Bullet[], index: number, delta: -1 | 1) => {
    const ids = profile.bullets.filter((b) => b.section === section && !isDraft(b)).map((b) => b.id);
    const from = ids.indexOf(among[index]?.id ?? '');
    const to = ids.indexOf(among[index + delta]?.id ?? '');
    if (from < 0 || to < 0) return;
    const a = ids[from];
    const b = ids[to];
    if (a === undefined || b === undefined) return;
    ids[from] = b;
    ids[to] = a;
    reorder.mutate({ section, ids });
  };

  const total = profile.bullets.filter(isActive).length;
  const roles = useMemo(
    () => [...new Set(profile.bullets.flatMap((b) => (b.group?.trim() ? [b.group.trim()] : [])))],
    [profile.bullets],
  );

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
          roles={roles}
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
              <span className="text-base font-normal text-ink-3 figure">{bullets.length}</span>
            </h2>
            <div className="flex flex-col divide-y divide-line-strong rounded-lg border border-line bg-surface">
              {byRole(bullets).map(({ role, items }) => (
                <div key={role}>
                  {role && (
                    <h3
                      dir="auto"
                      className="px-4 pt-3 font-sans text-sm font-semibold tracking-normal text-ink-2"
                    >
                      {role}
                    </h3>
                  )}
                  <ul className="flex flex-col divide-y divide-line">
                    {items.map((b, i) => (
                      <BulletRow
                        key={b.id}
                        bullet={b}
                        first={i === 0}
                        last={i === items.length - 1}
                        onMove={(delta) => {
                          move(section, items, i, delta);
                        }}
                        onArchive={() => {
                          archive.mutate(b);
                        }}
                      />
                    ))}
                  </ul>
                </div>
              ))}
            </div>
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
          {!isArchived(bullet) && (
            <IconButton
              icon="pen"
              label={en.app.edit}
              onClick={() => {
                setEditing(true);
              }}
            />
          )}
          <OverflowMenu
            quiet
            label={t.changeBullet}
            items={[
              ...(first
                ? []
                : [{ id: 'up', label: t.moveUp, icon: 'arrowUp' as const, onSelect: () => onMove(-1) }]),
              ...(last
                ? []
                : [{ id: 'down', label: t.moveDown, icon: 'arrowDown' as const, onSelect: () => onMove(1) }]),
              {
                id: 'archive',
                label: isArchived(bullet) ? t.unarchive : t.archive,
                icon: 'archive',
                onSelect: onArchive,
              },
            ]}
          >
            <span aria-hidden className="text-lg leading-none">
              ⋯
            </span>
          </OverflowMenu>
        </div>
      )}
    </li>
  );
}

function NewBulletForm({ roles, onDone }: { roles: string[]; onDone: () => void }) {
  const listId = useId();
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
          list={listId}
          value={group}
          onChange={(e) => {
            setGroup(e.target.value);
          }}
        />
      </Field>
      <datalist id={listId}>
        {roles.map((r) => (
          <option key={r} value={r} />
        ))}
      </datalist>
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
