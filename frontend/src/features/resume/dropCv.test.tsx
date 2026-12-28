import { fireEvent, screen } from '@testing-library/react';
import { expect, it } from 'vitest';
import { renderRoute, signInDemo } from '@/test/render';

it('takes a file dropped on the choices, and says so when it is a picture', async () => {
  signInDemo();
  renderRoute('/cv?add=1');
  const choose = await screen.findByRole('button', { name: 'Choose your CV' }, { timeout: 5000 });
  // The row of CVs would only push the upload down the page.
  expect(screen.queryByText('Your CVs')).not.toBeInTheDocument();
  const file = Object.assign(new File([], 'my-cv.png', { type: 'image/png' }), {
    arrayBuffer: () => Promise.resolve(new Uint8Array([0x89, 0x50, 0x4e, 0x47]).buffer),
  });
  fireEvent.drop(choose, { dataTransfer: { files: [file], types: ['Files'] } });
  expect(await screen.findByText(/That is a picture/)).toBeVisible();
});
