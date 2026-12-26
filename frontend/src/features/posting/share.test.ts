import { afterEach, expect, it, vi } from 'vitest';
import { shareJob, shareUrl } from './share';

const job = {
  title: 'Backend Intern',
  companyName: 'Nilewave',
  sourceUrl: 'https://jobs.example.com/1',
  applyUrl: 'https://jobs.example.com/1/apply',
};

afterEach(() => {
  Reflect.deleteProperty(navigator, 'share');
  Reflect.deleteProperty(navigator, 'clipboard');
});

const define = (name: 'share' | 'clipboard', value: unknown) => {
  Object.defineProperty(navigator, name, { value, configurable: true });
};

it('shares the job’s own public page, never an e-mail or script address', () => {
  expect(shareUrl(job)).toBe('https://jobs.example.com/1');
  expect(shareUrl({ sourceUrl: null, applyUrl: 'https://a.example/x' })).toBe('https://a.example/x');
  expect(shareUrl({ sourceUrl: 'javascript:alert(1)', applyUrl: 'mailto:hr@a.example' })).toBeNull();
});

it('uses the phone’s share sheet', async () => {
  const share = vi.fn().mockResolvedValue(undefined);
  define('share', share);
  await expect(shareJob(job)).resolves.toBe('shared');
  expect(share).toHaveBeenCalledWith(expect.objectContaining({ url: 'https://jobs.example.com/1' }));
});

it('copies nothing when the person closes the sheet', async () => {
  define('share', vi.fn().mockRejectedValue(new DOMException('closed', 'AbortError')));
  await expect(shareJob(job)).resolves.toBe('closed');
});

it('copies the link where there is no share sheet', async () => {
  const writeText = vi.fn().mockResolvedValue(undefined);
  define('clipboard', { writeText });
  await expect(shareJob(job)).resolves.toBe('copied');
  expect(writeText).toHaveBeenCalledWith('Backend Intern, Nilewave\nhttps://jobs.example.com/1');
});
