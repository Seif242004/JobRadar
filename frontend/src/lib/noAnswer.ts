import { ApiError, ServerUnavailableError } from './http/errors';

/**
 * Why there is no AI answer. A server with no model, a busy one and a used-up day each need something else
 * from the person, so they are never told one for the other.
 */
export type NoAnswer = 'notSetUp' | 'busy' | 'limit' | 'noUse' | 'offline' | 'refused' | 'failed';

export function whyNoAnswer(error: unknown): NoAnswer {
  if (error instanceof ServerUnavailableError || error instanceof TypeError) return 'offline';
  if (!(error instanceof ApiError)) return 'failed';
  switch (error.code) {
    case 'no-model-set-up':
      return 'notSetUp';
    case 'ai-busy':
      return 'busy';
    case 'ai-limit':
      return 'limit';
    case 'ai-no-use':
      return 'noUse';
  }
  if (error.status === 429) return 'busy';
  if (error.status === 400 || error.status === 413) return 'refused';
  // A server from before the reasons were told apart says "no-ai" for all of them, so nothing more is claimed.
  return 'failed';
}

/** Whether asking again can help. */
export const worthAnotherTry = (why: NoAnswer) => !['notSetUp', 'limit', 'refused'].includes(why);
