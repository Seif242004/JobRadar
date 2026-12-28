import { useState } from 'react';
import { CAREER_FIELDS, JOB_TYPES, LEVELS, REMOTE_POLICIES } from '@/api/common';
import { Button } from '@/components/ui/Button';
import { ChoiceGroup, Field, Input, ToggleGroup } from '@/components/ui/Field';
import {
  hiddenCompanies,
  hiddenWords,
  withoutCompany,
  withoutWord,
  withWord,
} from '@/features/matches/hiddenCompanies';
import { en } from '@/i18n/en';
import { onboarding as onboardingText } from '@/i18n/onboarding';
import { fmt } from '@/i18n/fmt';
import { chosenFields, roleIdeas, rolesAfterFieldChange, starterRoles, withRole } from './careerFields';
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
  const fields = chosenFields(value.fields);
  const ideas = value.fields ? roleIdeas(value.fields, value.rolesText).slice(0, 4) : [];
  return (
    <div className="grid gap-5">
      <CvPreferencesHint value={value} onChange={onChange} autoFill={autoFillFromCv} />
      {value.fields && (
        <div className="grid gap-1.5">
          <ToggleGroup
            label={t.fields}
            options={CAREER_FIELDS}
            value={fields}
            onChange={(next) => {
              if (next.length === 0) return; // one field always stays picked
              onChange({
                ...value,
                fields: next,
                rolesText: rolesAfterFieldChange(value.rolesText, value.fields, next),
              });
            }}
            labelOf={(f) => en.careerFields[f]}
          />
          <p className="text-sm text-ink-3">{t.fieldsHint}</p>
        </div>
      )}
      <div className="grid gap-2">
        <Field
          label={t.roles}
          hint={fmt(t.rolesHint, { examples: starterRoles(fields.slice(0, 1)).join(', ') })}
        >
          <Input
            value={value.rolesText}
            onChange={(e) => onChange({ ...value, rolesText: e.target.value })}
          />
        </Field>
        {ideas.length > 0 && (
          <div>
            <p className="mb-2 text-sm text-ink-3">{t.rolesIdeas}</p>
            <ul className="flex flex-wrap gap-2">
              {ideas.map((role) => (
                <li key={role}>
                  <Button
                    size="sm"
                    icon="plus"
                    aria-label={fmt(t.addRole, { role })}
                    onClick={() => onChange({ ...value, rolesText: withRole(value.rolesText, role) })}
                  >
                    {role}
                  </Button>
                </li>
              ))}
            </ul>
          </div>
        )}
      </div>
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
      <HiddenWords
        words={value.excludeKeywords}
        onChange={(excludeKeywords) => onChange({ ...value, excludeKeywords })}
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
  if (days === 21) return t.age.threeWeeks;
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

/** The words that keep a job out by its title. New accounts start with a few, so they have to be seen. */
function HiddenWords({ words, onChange }: { words: string[]; onChange: (words: string[]) => void }) {
  const [word, setWord] = useState('');
  const add = () => {
    if (!word.trim()) return;
    onChange(word.split(',').reduce((all, w) => (w.trim() ? withWord(all, w) : all), words));
    setWord('');
  };
  const own = hiddenWords(words);
  return (
    <div className="grid gap-2">
      <Field label={t.hiddenWords} hint={t.hiddenWordsHint}>
        <Input
          value={word}
          maxLength={120}
          placeholder={t.hiddenWordsExample}
          onChange={(e) => setWord(e.target.value)}
          onBlur={add}
          onKeyDown={(e) => {
            if (e.key !== 'Enter') return;
            e.preventDefault(); // adds the word instead of saving the form
            add();
          }}
        />
      </Field>
      {own.length > 0 && (
        <ul className="flex flex-wrap gap-2" aria-label={t.hiddenWords}>
          {own.map((w) => (
            <li key={w}>
              <Button
                size="sm"
                icon="x"
                aria-label={fmt(t.showWord, { word: w })}
                onClick={() => onChange(withoutWord(words, w))}
              >
                {w}
              </Button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
