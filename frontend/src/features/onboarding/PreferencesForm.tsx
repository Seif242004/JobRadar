import { JOB_TYPES, LEVELS, REMOTE_POLICIES } from '@/api/common';
import { Field, Input, ToggleGroup } from '@/components/ui/Field';
import { en } from '@/i18n/en';
import { CvPreferencesHint } from './CvPreferencesHint';
import type { PreferencesFormValue } from './prefsForm';

const t = en.onboarding;

/** Search preferences, shared by the onboarding wizard and Settings. */
export function PreferencesForm({
  value,
  onChange,
  autoFillFromCv = false,
}: {
  value: PreferencesFormValue;
  onChange: (v: PreferencesFormValue) => void;
  /** Put the CV's suggestions straight into the form (a fresh account in onboarding). */
  autoFillFromCv?: boolean;
}) {
  return (
    <div className="grid gap-5">
      <CvPreferencesHint value={value} onChange={onChange} autoFill={autoFillFromCv} />
      <Field label={t.roles} hint={t.rolesHint}>
        <Input value={value.rolesText} onChange={(e) => onChange({ ...value, rolesText: e.target.value })} />
      </Field>
      <ToggleGroup
        label={t.levels}
        options={LEVELS}
        value={value.levels}
        onChange={(levels) => onChange({ ...value, levels })}
        labelOf={(l) => en.levels[l]}
      />
      <Field label={t.cities} hint={t.citiesHint}>
        <Input
          value={value.citiesText}
          onChange={(e) => onChange({ ...value, citiesText: e.target.value })}
        />
      </Field>
      <ToggleGroup
        label={t.remote}
        options={REMOTE_POLICIES}
        value={value.remote}
        onChange={(remote) => onChange({ ...value, remote })}
        labelOf={(r) => en.remote[r]}
      />
      <ToggleGroup
        label={t.jobTypes}
        options={JOB_TYPES}
        value={value.jobTypes}
        onChange={(jobTypes) => onChange({ ...value, jobTypes })}
        labelOf={(j) => en.jobTypes[j]}
      />
      <div className="grid gap-4 sm:grid-cols-2">
        <Field label={`${t.maxAge} (${t.maxAgeUnit})`}>
          <Input
            type="number"
            min={1}
            max={60}
            inputMode="numeric"
            value={value.maxPostingAgeDays}
            onChange={(e) =>
              onChange({
                ...value,
                maxPostingAgeDays: Math.max(1, Math.min(60, Number(e.target.value) || 1)),
              })
            }
          />
        </Field>
        <Field label={t.dailyCap} hint={t.dailyCapHint}>
          <Input
            type="number"
            min={1}
            max={50}
            inputMode="numeric"
            value={value.dailyApplicationCap}
            onChange={(e) =>
              onChange({
                ...value,
                dailyApplicationCap: Math.max(1, Math.min(50, Number(e.target.value) || 1)),
              })
            }
          />
        </Field>
      </div>
    </div>
  );
}
