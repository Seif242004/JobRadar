import { z } from 'zod';

/** RFC 9457 problem detail, as every JobRadar service returns it. */
export const problemSchema = z.object({
  type: z.string().optional(),
  title: z.string().optional(),
  status: z.number().optional(),
  detail: z.string().optional(),
  instance: z.string().optional(),
  errors: z
    .array(z.object({ field: z.string().optional(), message: z.string().optional() }).loose())
    .optional(),
});
export type Problem = z.infer<typeof problemSchema>;

/** What to tell a person when the server gave a status and no words, as its front door does. */
function plainStatus(status: number): string {
  if (status === 403) return 'Your account is not allowed to do this.';
  if (status === 404) return 'This is no longer there. Reload the page to see what is.';
  if (status === 409) return 'Something changed in the meantime. Reload the page and try again.';
  if (status === 413) return 'That file is too big.';
  if (status === 429) return 'Too many tries in a row. Wait a minute, then try again.';
  if (status >= 500) return 'JobRadar had a problem just now. Try again in a moment.';
  return 'That did not work. Reload the page and try again.';
}

export class ApiError extends Error {
  readonly status: number;
  readonly problem: Problem;

  constructor(status: number, problem: Problem) {
    super(problem.detail ?? problem.title ?? plainStatus(status));
    this.name = 'ApiError';
    this.status = status;
    this.problem = problem;
  }

  /** The last path segment of the problem type, e.g. "daily-cap-reached". */
  get code(): string | undefined {
    return this.problem.type?.split('/').pop();
  }
}

/** The server answered, but not with the shape this client was built against. */
export class ContractError extends Error {
  readonly issues: z.core.$ZodIssue[];
  constructor(path: string, issues: z.core.$ZodIssue[]) {
    super(`Unexpected response from ${path}`);
    this.name = 'ContractError';
    this.issues = issues;
  }
}

/** Raised when the session cannot be refreshed; the app sends the user back to sign in. */
export class SessionExpiredError extends Error {
  constructor() {
    super('Your session ended. Sign in again to continue.');
    this.name = 'SessionExpiredError';
  }
}

/**
 * The session could not be refreshed because the server did not answer (asleep for too long, down,
 * or the network dropped). The session is kept: the next request tries again, so a slow wake-up or
 * a flaky connection never signs anyone out.
 */
export class ServerUnavailableError extends Error {
  readonly status: number | undefined;
  constructor(status?: number) {
    super('JobRadar did not answer just now. You are still signed in, so try again in a moment.');
    this.name = 'ServerUnavailableError';
    this.status = status;
  }
}

/** For what only the newest server can do: the website goes live first, and an older server answers 404. */
export const newToServer = (error: unknown) =>
  error instanceof ApiError && error.status === 404
    ? 'The server does not have this yet. It works once the new version is running.'
    : messageOf(error);

export function messageOf(error: unknown): string {
  if (error instanceof ApiError || error instanceof SessionExpiredError) return error.message;
  if (error instanceof ContractError)
    return 'That may have worked, but the answer could not be read. Reload to see where things stand.';
  if (error instanceof TypeError) return 'Cannot reach JobRadar. Check your connection and try again.';
  if (error instanceof Error) return error.message;
  return 'Something went wrong.';
}
