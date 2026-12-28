import { describe, expect, it } from 'vitest';
import { addSkill } from './addSkill';
import { emptyResume, type Resume } from './model';

const cv = (...skills: [string, string][]): Resume => ({
  ...emptyResume(),
  skills: skills.map(([label, items], i) => ({ id: String(i), label, items })),
});
const items = (r: Resume) => r.skills.map((s) => s.items);

describe('adding a skill the person says they have', () => {
  it('puts it with the tools, spelled as the job spells it', () => {
    const r = cv(['Languages', 'Java, SQL'], ['Tools', 'Excel, Power BI.']);
    expect(items(addSkill(r, 'sap', 'Experience with SAP is a plus'))).toEqual([
      'Java, SQL',
      'Excel, Power BI, SAP',
    ]);
  });
  it('keeps the separator the CV uses, and falls back to the last group', () => {
    expect(items(addSkill(cv(['Accounting', 'IFRS | Audit']), 'excel', 'Excel'))).toEqual([
      'IFRS | Audit | Excel',
    ]);
  });
  it('starts a skills section where there is none', () => {
    expect(items(addSkill(cv(), 'excel', 'Excel'))).toEqual(['Excel']);
  });
});
