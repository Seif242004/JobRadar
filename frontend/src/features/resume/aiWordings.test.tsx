import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { beforeEach, describe, expect, it } from 'vitest';
import { server } from '@/mocks/server';
import { renderRoute, signInDemo } from '@/test/render';
import { listVersions, setVersionKind } from './library';
import { sampleResume } from './samples';
import { loadResume, saveResume } from './storage';

const WEAK = 'I was responsible for the reports of the store';
const GOOD = 'Prepared the reports of the store';
const SENDS = /Sends this line and the title above it to an AI model run by NVIDIA/;

/** A CV with one weak line, open on it. */
async function openWeakLine() {
  const user = userEvent.setup();
  renderRoute('/cv');
  await screen.findByRole('heading', { name: 'Your CV score' });
  const more = screen.queryByRole('button', { name: /^Show \d+ more/ });
  if (more) await user.click(more);
  for (const row of screen.getAllByRole('button', { expanded: false })) {
    if (screen.queryByText(WEAK)) break;
    if (row.getAttribute('aria-controls')) await user.click(row);
  }
  expect(screen.getByText(WEAK)).toBeInTheDocument();
  return user;
}

describe('AI wordings for one line', () => {
  let sent: unknown[] = [];
  const answer = (respond: () => Response) =>
    server.use(
      http.post('*/api/cv-line', async ({ request }) => {
        sent.push(await request.json());
        return respond();
      }),
    );

  beforeEach(() => {
    sent = [];
    localStorage.clear();
    signInDemo();
    const cv = sampleResume();
    cv.experience[0]!.bullets[0] = WEAK;
    saveResume(cv);
  });

  it('sends the line and its title only when asked, says so, and puts the chosen wording in', async () => {
    answer(() => HttpResponse.json({ options: [GOOD, WEAK], model: 'test' }));
    const user = await openWeakLine();
    expect(screen.getByText(SENDS)).toBeInTheDocument();
    expect(sent).toHaveLength(0);

    await user.click(screen.getByRole('button', { name: 'Reword with AI' }));
    await user.click(await screen.findByRole('radio', { name: new RegExp(GOOD) }));
    expect(sent).toEqual([{ kind: 'BULLET', text: WEAK, title: sampleResume().experience[0]!.role }]);

    const use = screen.getAllByRole('button', { name: 'Use this' }).at(-1)!;
    await user.click(use);
    await waitFor(() => expect(loadResume()?.experience[0]?.bullets[0]).toBe(GOOD));
  });

  it('says so when the AI has nothing better, and keeps its own suggestion', async () => {
    answer(() =>
      HttpResponse.json({ type: 'https://jobradar.dev/problems/ai-no-use', title: 'x' }, { status: 503 }),
    );
    const user = await openWeakLine();
    await user.click(screen.getByRole('button', { name: 'Reword with AI' }));
    expect(await screen.findByText(/No AI wording this time/)).toBeInTheDocument();
    expect(loadResume()?.experience[0]?.bullets[0]).toBe(WEAK);
  });

  it('says that the model is busy when it is, not that it had nothing better', async () => {
    answer(() =>
      HttpResponse.json({ type: 'https://jobradar.dev/problems/ai-busy', title: 'x' }, { status: 503 }),
    );
    const user = await openWeakLine();
    await user.click(screen.getByRole('button', { name: 'Reword with AI' }));
    expect(await screen.findByText(/too busy or slow right now/)).toBeInTheDocument();
  });

  it('is never offered for the Main CV', async () => {
    setVersionKind(listVersions().find((v) => v.active)!.id, 'main');
    await openWeakLine();
    expect(screen.queryByRole('button', { name: 'Reword with AI' })).not.toBeInTheDocument();
  });
});
