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
    expect(filters.fit).toBeUndefined();
    expect(filters.kind).toEqual(['INTERNSHIP', 'WORKING_STUDENT']);
    expect(filters.remote).toEqual(['REMOTE']);
    expect(filters.postedWithinDays).toBe(7);
    expect(activeCount(sp)).toBe(10);
  });

  it('ignores a made-up date range and defaults to top matches', () => {
    const { view, filters, bandChosen } = readFilters(new URLSearchParams('days=999'));
    expect(view).toBe('TOP');
    expect(filters.fit).toBe('TOP');
    expect(filters.band).toBeUndefined();
    expect(bandChosen).toBe(false);
    expect(filters.postedWithinDays).toBeUndefined();
  });

  it('reads a fit level, the closing-soon tab and links from before fit levels', () => {
    expect(readFilters(new URLSearchParams('band=GOOD')).filters).toMatchObject({ fit: 'GOOD' });
    expect(readFilters(new URLSearchParams('band=DEADLINE')).filters).toMatchObject({
      band: 'DEADLINE',
      fit: undefined,
    });
    expect(readFilters(new URLSearchParams('band=HOT')).view).toBe('TOP');
    expect(readFilters(new URLSearchParams('band=WARM')).view).toBe('GOOD');
    expect(readFilters(new URLSearchParams('band=BACKLOG')).view).toBe('POSSIBLE');
    expect(matchQuery({ fit: 'TOP' })).toContain('fit=TOP');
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
