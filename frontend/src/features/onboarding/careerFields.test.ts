import { describe, expect, it } from 'vitest';
import { chosenFields, roleIdeas, rolesAfterFieldChange, starterRoles, withRole } from './careerFields';

describe('career fields', () => {
  it('reads an account without a field as tech', () => {
    expect(chosenFields(undefined)).toEqual(['TECH']);
    expect(chosenFields([])).toEqual(['TECH']);
    expect(chosenFields(['MECHATRONICS', 'FINANCE'])).toEqual(['FINANCE', 'MECHATRONICS']);
  });

  it('moves untouched starter roles to the new fields', () => {
    const tech = starterRoles(['TECH']).join(', ');
    expect(rolesAfterFieldChange(tech, ['TECH'], ['FINANCE'])).toBe('Accountant, Financial Analyst');
    expect(rolesAfterFieldChange('', [], ['MECHATRONICS'])).toBe(
      'Mechatronics Engineer, Automation Engineer',
    );
  });

  it('keeps roles the person typed', () => {
    expect(rolesAfterFieldChange('Java Developer', ['TECH'], ['TECH', 'FINANCE'])).toBe('Java Developer');
  });

  it('offers the roles of the chosen fields that are not there yet', () => {
    const ideas = roleIdeas(['FINANCE'], 'accountant');
    expect(ideas).not.toContain('Accountant');
    expect(ideas[0]).toBe('Financial Analyst');
    expect(withRole('Accountant', 'Auditor')).toBe('Accountant, Auditor');
  });
});
