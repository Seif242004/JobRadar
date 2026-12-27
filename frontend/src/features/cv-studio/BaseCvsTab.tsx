import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { SECTIONS, isActive, profileApi, type BaseCv, type Profile } from '@/api/profile';
import { qk } from '@/api/queryKeys';
import { Button } from '@/components/ui/Button';
import { Dialog } from '@/components/ui/Dialog';
import { EmptyState } from '@/components/ui/EmptyState';
import { Checkbox, Field, Input } from '@/components/ui/Field';
import { useToast } from '@/components/ui/toastContext';
import { en } from '@/i18n/en';
import { cv as cvText } from '@/i18n/cv';
import { fmt } from '@/i18n/fmt';
import { messageOf } from '@/lib/http/errors';

const t = cvText;

export function BaseCvsTab({ profile }: { profile: Profile }) {
  const queryClient = useQueryClient();
  const toast = useToast();
  const [openId, setOpenId] = useState<string | null>(null);
  const [deleting, setDeleting] = useState<BaseCv | null>(null);
  const invalidate = () => void queryClient.invalidateQueries({ queryKey: qk.profile, exact: true });

  const create = useMutation({
    mutationFn: () =>
      profileApi.createBaseCv({
        name: `${t.newBaseCv} ${profile.baseCvs.length + 1}`,
        bulletIds: profile.bullets.filter(isActive).map((b) => b.id),
      }),
    onSuccess: (cv) => {
      queryClient.setQueryData<Profile>(qk.profile, (p) => (p ? { ...p, baseCvs: [...p.baseCvs, cv] } : p));
      setOpenId(cv.id);
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  const remove = useMutation({
    mutationFn: (id: string) => profileApi.deleteBaseCv(id),
    onSuccess: (_v, id) => {
      queryClient.setQueryData<Profile>(qk.profile, (p) =>
        p ? { ...p, baseCvs: p.baseCvs.filter((c) => c.id !== id) } : p,
      );
      setDeleting(null);
      invalidate();
    },
    onError: (e) => toast.show(messageOf(e), 'error'),
  });

  const trackName = (cv: BaseCv) =>
    profile.tracks.find((tr) => tr.baseCvId === cv.id || tr.id === cv.trackId)?.name;

  return (
    <div className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <p className="text-ink-2">{t.baseCvsLede}</p>
        <Button
          size="sm"
          variant="primary"
          icon="plus"
          loading={create.isPending}
          onClick={() => create.mutate()}
        >
          {t.newBaseCv}
        </Button>
      </div>
      {profile.baseCvs.length === 0 ? (
        <EmptyState icon="file" body={t.noBaseCvs} />
      ) : (
        <ul className="flex flex-col divide-y divide-line rounded-lg border border-line bg-surface">
          {profile.baseCvs.map((cv) => (
            <li key={cv.id} className="flex flex-col gap-3 p-4">
              <div className="flex flex-wrap items-center gap-3">
                <div className="min-w-0 flex-1">
                  <p className="font-medium text-ink">{cv.name}</p>
                  <p className="text-sm text-ink-3">
                    {fmt(t.bulletsSelected, { n: cv.bulletIds.length })}
                    {trackName(cv) && <span className="ml-3">{trackName(cv)}</span>}
                  </p>
                </div>
                <Button
                  size="sm"
                  aria-expanded={openId === cv.id}
                  onClick={() => {
                    setOpenId(openId === cv.id ? null : cv.id);
                  }}
                >
                  {en.app.edit}
                </Button>
                <Button
                  size="sm"
                  variant="ghost"
                  icon="trash"
                  onClick={() => {
                    setDeleting(cv);
                  }}
                >
                  {en.app.remove}
                </Button>
              </div>
              {openId === cv.id && (
                <BaseCvEditor
                  cv={cv}
                  profile={profile}
                  onSaved={() => {
                    setOpenId(null);
                    invalidate();
                  }}
                />
              )}
            </li>
          ))}
        </ul>
      )}
      <Dialog
        open={deleting !== null}
        onClose={() => {
          setDeleting(null);
        }}
        title={t.deleteBaseCv}
        footer={
          <>
            <Button
              onClick={() => {
                setDeleting(null);
              }}
            >
              {en.app.cancel}
            </Button>
            <Button
              variant="danger"
              loading={remove.isPending}
              onClick={() => deleting && remove.mutate(deleting.id)}
            >
              {t.deleteBaseCv}
            </Button>
          </>
        }
      >
        <p>{fmt(t.deleteBaseCvBody, { name: deleting?.name ?? '' })}</p>
      </Dialog>
    </div>
  );
}

function BaseCvEditor({ cv, profile, onSaved }: { cv: BaseCv; profile: Profile; onSaved: () => void }) {
  const toast = useToast();
  const [name, setName] = useState(cv.name);
  const [selected, setSelected] = useState(() => new Set(cv.bulletIds));
  const save = useMutation({
    mutationFn: async () => {
      if (name.trim() !== cv.name) await profileApi.renameBaseCv(cv.id, name.trim());
      // Keep the profile's order for the selected bullets.
      await profileApi.setBaseCvBullets(
        cv.id,
        profile.bullets.filter((b) => selected.has(b.id) && isActive(b)).map((b) => b.id),
      );
    },
    onSuccess: onSaved,
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  return (
    <form
      className="flex flex-col gap-4 rounded-md border border-line p-4"
      onSubmit={(e) => {
        e.preventDefault();
        save.mutate();
      }}
    >
      <Field label={t.baseCvName}>
        <Input
          value={name}
          onChange={(e) => {
            setName(e.target.value);
          }}
        />
      </Field>
      {SECTIONS.map((section) => {
        const bullets = profile.bullets.filter((b) => b.section === section && isActive(b));
        if (bullets.length === 0) return null;
        return (
          <fieldset key={section} className="flex flex-col gap-2">
            <legend className="mb-1 text-sm font-medium text-ink">{t.sections[section]}</legend>
            {bullets.map((b) => (
              <Checkbox
                key={b.id}
                label={b.text}
                checked={selected.has(b.id)}
                onChange={(e) => {
                  const next = new Set(selected);
                  if (e.target.checked) next.add(b.id);
                  else next.delete(b.id);
                  setSelected(next);
                }}
              />
            ))}
          </fieldset>
        );
      })}
      <div>
        <Button type="submit" variant="primary" loading={save.isPending} disabled={!name.trim()}>
          {en.app.save}
        </Button>
      </div>
    </form>
  );
}
