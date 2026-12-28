import { describe, expect, it } from 'vitest';
import { ApiError, ServerUnavailableError } from './http/errors';
import { whyNoAnswer, worthAnotherTry } from './noAnswer';

const problem = (status: number, slug?: string) =>
  new ApiError(status, slug ? { type: `https://jobradar.dev/problems/${slug}` } : {});

describe('why there is no AI answer', () => {
  it.each([
    [problem(503, 'no-model-set-up'), 'notSetUp', false],
    [problem(503, 'ai-busy'), 'busy', true],
    [problem(503, 'ai-limit'), 'limit', false],
    [problem(503, 'ai-no-use'), 'noUse', true],
    [problem(429), 'busy', true],
    [problem(400, 'validation'), 'refused', false],
    // What the server said for every one of these before.
    [problem(503, 'no-ai'), 'failed', true],
    [problem(500), 'failed', true],
    [new ServerUnavailableError(), 'offline', true],
    [new TypeError('Failed to fetch'), 'offline', true],
    [new Error('odd'), 'failed', true],
  ] as const)('%s is %s', (error, why, again) => {
    expect(whyNoAnswer(error)).toBe(why);
    expect(worthAnotherTry(why)).toBe(again);
  });
});
