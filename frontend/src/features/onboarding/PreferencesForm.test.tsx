import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import { describe, expect, it } from 'vitest';
import { renderWithProviders, signInDemo } from '@/test/render';
import { PreferencesForm } from './PreferencesForm';
import { prefsToForm, type PreferencesFormValue } from './prefsForm';

const start = prefsToForm({
  roles: ['Backend Engineer'],
  levels: ['INTERN'],
  cities: ['Cairo'],
  remote: [],
  jobTypes: ['INTERNSHIP'],
  maxPostingAgeDays: 21,
  excludeKeywords: [],
  timezone: 'Africa/Cairo',
  dailyApplicationCap: 10,
  onboardingCompletedAt: null,
});

let latest: PreferencesFormValue = start;

function Harness() {
  const [value, setValue] = useState(start);
  return (
    <PreferencesForm
      value={value}
      onChange={(v) => {
        latest = v;
        setValue(v);
      }}
    />
  );
}

describe('PreferencesForm', () => {
  it('picks the posting age from a few choices and keeps an unusual saved value', async () => {
    signInDemo();
    const user = userEvent.setup();
    renderWithProviders(<Harness />);
    const ages = screen.getByRole('radiogroup', { name: 'Show postings from the last' });
    expect(screen.getByRole('radio', { name: '21 days' })).toHaveAttribute('aria-checked', 'true');
    await user.click(screen.getByRole('radio', { name: 'Week' }));
    expect(latest.maxPostingAgeDays).toBe(7);
    expect(ages).toBeInTheDocument();
  });

  it('lets the daily cap be cleared and retyped without jumping', async () => {
    signInDemo();
    const user = userEvent.setup();
    renderWithProviders(<Harness />);
    const cap = screen.getByLabelText('Daily application cap');
    await user.clear(cap);
    await user.type(cap, '5');
    expect(cap).toHaveValue(5);
    expect(latest.dailyApplicationCap).toBe(5);
    await user.clear(cap);
    await user.type(cap, '99');
    await user.tab();
    expect(latest.dailyApplicationCap).toBe(50);
    expect(cap).toHaveValue(50);
  });
});
