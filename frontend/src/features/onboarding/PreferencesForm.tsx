import { useState } from 'react';
import { JOB_TYPES, LEVELS, REMOTE_POLICIES } from '@/api/common';
import { Button } from '@/components/ui/Button';
import { ChoiceGroup, Field, Input, ToggleGroup } from '@/components/ui/Field';
import { hiddenCompanies, withoutCompany } from '@/features/matches/hiddenCompanies';
import { en } from '@/i18n/en';
import { onboarding as onboardingText } from '@/i18n/onboarding';
import { fmt } from '@/i18n/fmt';
import { CvPreferencesHint } from './CvPreferencesHint';
import type { PreferencesFormValue } from './prefsForm';

const t = onboardingText;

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
  const hidden = hiddenCompanies(value.excludeKeywords);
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
      <ChoiceGroup
        label={t.maxAge}
        options={ageOptions(value.maxPostingAgeDays)}
        value={value.maxPostingAgeDays}
        onChange={(maxPostingAgeDays) => onChange({ ...value, maxPostingAgeDays })}
        labelOf={ageLabel}
      />
      {hidden.length > 0 && (
        <fieldset className="flex flex-col gap-2">
          <legend className="mb-1 text-sm font-medium">{t.hiddenCompanies}</legend>
          <ul className="flex flex-wrap gap-2">
            {hidden.map((name) => (
              <li key={name}>
                <Button
                  size="sm"
                  icon="x"
                  aria-label={fmt(t.showCompany, { company: name })}
                  onClick={() =>
                    onChange({ ...value, excludeKeywords: withoutCompany(value.excludeKeywords, name) })
                  }
                >
                  {name}
                </Button>
              </li>
            ))}
          </ul>
          <p className="text-sm text-ink-3">{t.hiddenCompaniesHint}</p>
        </fieldset>
      )}
      <Field label={t.dailyCap} hint={t.dailyCapHint}>
        <CapInput
          value={value.dailyApplicationCap}
          onChange={(dailyApplicationCap) => onChange({ ...value, dailyApplicationCap })}
        />
      </Field>
    </div>
  );
}

const AGE_CHOICES = [1, 3, 7, 14, 30] as const;

/** The usual windows, plus whatever the account already has if it is something else. */
function ageOptions(current: number): number[] {
  const all: number[] = [...AGE_CHOICES];
  if (!all.includes(current)) all.push(current);
  return all.sort((a, b) => a - b);
}

function ageLabel(days: number): string {
  if (days === 1) return t.age.day;
  if (days === 7) return t.age.week;
  if (days === 14) return t.age.twoWeeks;
  if (days === 30) return t.age.month;
  return fmt(t.age.days, { n: days });
}

/**
 * A number between 1 and 50 that can be cleared and retyped: it is only pulled into range when the
 * field loses focus, so deleting "10" to type "5" does not turn into "15".
 */
function CapInput({
  value,
  onChange,
  ...field
}: {
  value: number;
  onChange: (v: number) => void;
  /** id and aria props from the surrounding Field. */
  id?: string;
  'aria-describedby'?: string;
  'aria-invalid'?: boolean;
}) {
  const [text, setText] = useState(String(value));
  const [focused, setFocused] = useState(false);
  return (
    <Input
      {...field}
      type="number"
      min={1}
      max={50}
      inputMode="numeric"
      className="max-w-32"
      value={focused ? text : String(value)}
      onFocus={() => {
        setText(String(value));
        setFocused(true);
      }}
      onChange={(e) => {
        setText(e.target.value);
        const n = Number(e.target.value);
        if (e.target.value !== '' && Number.isInteger(n) && n >= 1 && n <= 50) onChange(n);
      }}
      onBlur={() => {
        setFocused(false);
        const n = Number(text);
        onChange(Number.isFinite(n) && text !== '' ? Math.max(1, Math.min(50, Math.round(n))) : value);
      }}
    />
  );
}
