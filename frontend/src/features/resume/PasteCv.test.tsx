import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { expect, it, vi } from 'vitest';
import type { Resume } from './model';
import { PasteCv } from './PasteCv';

it('reads a pasted CV into its parts, and asks for more when there is too little', async () => {
  const user = userEvent.setup();
  const onRead = vi.fn<(r: Resume) => void>();
  render(<PasteCv onClose={vi.fn()} onRead={onRead} />);
  const box = screen.getByLabelText('The text of your CV');
  await user.type(box, 'Mona');
  await user.click(screen.getByRole('button', { name: 'Read it' }));
  expect(screen.getByText(/too little/)).toBeInTheDocument();
  expect(onRead).not.toHaveBeenCalled();
  await user.clear(box);
  await user.click(box);
  await user.paste(
    [
      'Mona Adel',
      'mona.adel@example.com | Cairo, Egypt',
      '',
      'Experience',
      'Accountant, Karnak Traders, Jan 2025 - Present',
      '- Posted 200 invoices a month',
      'Skills',
      'Excel, SAP',
    ].join('\n'),
  );
  await user.click(screen.getByRole('button', { name: 'Read it' }));
  const cv = onRead.mock.calls[0]?.[0];
  // Never a file of the person's, so it is set on a clean page.
  expect(cv).toMatchObject({ name: 'Mona Adel', origin: 'editor', look: 'clean' });
  expect(cv?.experience[0]).toMatchObject({ role: 'Accountant', company: 'Karnak Traders', end: 'Present' });
  expect(cv?.skills[0]?.items).toBe('Excel, SAP');
});
