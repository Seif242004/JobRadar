import { expect, it } from 'vitest';
import { followUpMessage } from './followUpMessage';

const about = { title: 'Junior Accountant', company: 'Sahel Insurance', sentAt: '2026-12-10T09:00:00Z' };

it('asks where an application stands, by its date', () => {
  const m = followUpMessage(about, 'Mona Sample');
  expect(m.body).toContain('10 Dec');
  expect(m.body.endsWith('Best regards,\nMona Sample')).toBe(true);
});

it('never accepts an offer for the person', () => {
  const m = followUpMessage({ ...about, kind: 'offer' }, 'Mona Sample');
  expect(m.subject).toBe('Your offer for the Junior Accountant position');
  expect(m.body).toContain('in writing');
  expect(m.body).not.toMatch(/accept/i);
});

it.each(['reply', 'thanks', 'feedback'] as const)('fills the %s message in', (kind) => {
  const m = followUpMessage({ ...about, kind }, '');
  expect(m.body.startsWith('Hi Sahel Insurance team,')).toBe(true);
  expect(m.subject + m.body).not.toContain('{');
});
