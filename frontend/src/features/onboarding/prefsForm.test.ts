import { describe, expect, it } from 'vitest';
import type { CvPreferences } from '@/api/profile';
import { applyCvPreferences, matchesCv, prefsToForm } from './prefsForm';

const form = prefsToForm({
  roles: ['Backend Engineer'],
  levels: ['MID'],
  cities: ['Cairo'],
  remote: ['REMOTE'],
  jobTypes: ['FULL_TIME'],
  maxPostingAgeDays: 21,
  excludeKeywords: [],
  timezone: 'Africa/Cairo',
  dailyApplicationCap: 10,
  onboardingCompletedAt: null,
});

const student: CvPreferences = {
  roles: ['Java Backend Developer', 'AI Engineer'],
  levels: ['INTERN', 'JUNIOR'],
  jobTypes: ['INTERNSHIP', 'WORKING_STUDENT'],
  fields: ['TECH'],
  stage: 'STUDENT',
  graduationYear: 2027,
  evidence: {},
};

describe('CV preference suggestions', () => {
  it('replaces roles, levels and job types and keeps everything else', () => {
    const next = applyCvPreferences(form, student);
    expect(next.rolesText).toBe('Java Backend Developer, AI Engineer');
    expect(next.levels).toEqual(['INTERN', 'JUNIOR']);
    expect(next.jobTypes).toEqual(['INTERNSHIP', 'WORKING_STUDENT']);
    expect(next.citiesText).toBe('Cairo');
    expect(next.remote).toEqual(['REMOTE']);
  });

  it('leaves a field alone when the CV says nothing about it', () => {
    const next = applyCvPreferences(form, { ...student, levels: [], jobTypes: [], stage: 'UNKNOWN' });
    expect(next.levels).toEqual(['MID']);
    expect(next.jobTypes).toEqual(['FULL_TIME']);
  });

  it('knows when the form already uses the suggestion, in any order', () => {
    expect(matchesCv(form, student)).toBe(false);
    const used = applyCvPreferences(form, student);
    expect(matchesCv({ ...used, levels: ['JUNIOR', 'INTERN'] }, student)).toBe(true);
  });
});
