import { describe, expect, it } from 'vitest';
import { matchQuery } from '@/api/matching';
import { activeCount, presetOn, readFilters } from './filters';

describe('match filters in the URL', () => {
  it('reads every filter and drops values the server would refuse', () => {
    const sp = new URLSearchParams(
      'band=ALL&kind=internship,working_student,ASTRONAUT&level=STUDENT&field=SOFTWARE&country=Egypt&anywhere=1&remote=REMOTE,MOON&days=7&students=1&salary=1&q=java&company=Acme',
    );
    const { view, filters } = readFilters(sp);
    expect(view).toBe('ALL');
    expect(filters.band).toBeUndefined();
    expect(filters.kind).toEqual(['INTERNSHIP', 'WORKING_STUDENT']);
    expect(filters.remote).toEqual(['REMOTE']);
    expect(filters.postedWithinDays).toBe(7);
    expect(activeCount(sp)).toBe(10);
  });

  it('ignores a made-up date range and defaults to the Hot band', () => {
    const { view, filters, bandChosen } = readFilters(new URLSearchParams('days=999'));
    expect(view).toBe('HOT');
    expect(bandChosen).toBe(false);
    expect(filters.postedWithinDays).toBeUndefined();
  });

  it('builds the query the server reads, sending remoteAnywhere only with a country', () => {
    const q = matchQuery({
      band: 'HOT',
      kind: ['INTERNSHIP', 'WORKING_STUDENT'],
      remoteAnywhere: true,
      students: true,
    });
    const sp = new URLSearchParams(q.slice(1));
    expect(sp.get('kind')).toBe('INTERNSHIP,WORKING_STUDENT');
    expect(sp.get('students')).toBe('true');
    expect(sp.has('remoteAnywhere')).toBe(false);
    expect(sp.has('salary')).toBe(false);
    const withCountry = new URLSearchParams(
      matchQuery({ country: ['Egypt'], remoteAnywhere: true }).slice(1),
    );
    expect(withCountry.get('remoteAnywhere')).toBe('true');
  });

  it('knows when a quick pick is on', () => {
    const sp = new URLSearchParams('kind=INTERNSHIP,WORKING_STUDENT&band=ALL');
    expect(presetOn(sp, { kind: 'INTERNSHIP,WORKING_STUDENT' })).toBe(true);
    expect(presetOn(sp, { remote: 'REMOTE' })).toBe(false);
  });
});
