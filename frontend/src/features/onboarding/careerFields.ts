import { CAREER_FIELDS, type CareerField } from '@/api/common';
import { splitList } from '@/lib/useDraft';

/** Roles people in each field start from in Egypt; the first two fill a new account. */
const ROLES: Record<CareerField, readonly string[]> = {
  TECH: [
    'Backend Engineer',
    'Software Engineer',
    'Full-Stack Developer',
    'Data Analyst',
    'AI Engineer',
    'QA Engineer',
  ],
  FINANCE: [
    'Accountant',
    'Financial Analyst',
    'Auditor',
    'Tax Associate',
    'Credit Analyst',
    'Treasury Analyst',
  ],
  BUSINESS: [
    'Marketing Specialist',
    'Business Analyst',
    'HR Specialist',
    'Supply Chain Specialist',
    'Sales Executive',
    'Operations Coordinator',
  ],
  MECHATRONICS: [
    'Mechatronics Engineer',
    'Automation Engineer',
    'Mechanical Design Engineer',
    'Electrical Engineer',
    'Maintenance Engineer',
    'Process Engineer',
  ],
};
const STARTERS = 2;

/** An account that never chose a field looks for tech jobs. */
export const chosenFields = (fields: readonly CareerField[] | undefined): CareerField[] =>
  fields?.length ? CAREER_FIELDS.filter((f) => fields.includes(f)) : ['TECH'];

export const starterRoles = (fields: readonly CareerField[]): string[] =>
  chosenFields(fields).flatMap((f) => ROLES[f].slice(0, STARTERS));

/** Roles of the chosen fields that the text does not name yet. */
export function roleIdeas(fields: readonly CareerField[] | undefined, rolesText: string): string[] {
  const have = splitList(rolesText).map((r) => r.toLowerCase());
  return chosenFields(fields)
    .flatMap((f) => ROLES[f])
    .filter((r) => !have.includes(r.toLowerCase()));
}

export const withRole = (rolesText: string, role: string): string =>
  [...splitList(rolesText), role].join(', ');

/**
 * The roles after the fields change. Starter roles nobody touched follow the fields; roles the person typed
 * stay, and the ideas under the field offer the rest.
 */
export function rolesAfterFieldChange(
  rolesText: string,
  before: readonly CareerField[] | undefined,
  after: readonly CareerField[],
): string {
  const untouched = splitList(rolesText).join() === starterRoles(chosenFields(before)).join();
  return untouched || !rolesText.trim() ? starterRoles(after).join(', ') : rolesText;
}
