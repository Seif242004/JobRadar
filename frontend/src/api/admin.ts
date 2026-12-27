import { z } from 'zod';
import { request } from '@/lib/http/client';

/** identity-service via /api/admin/** (admins only, read-only). */
export const overviewSchema = z.object({
  people: z.number(),
  seenThisWeek: z.number(),
  joinedThisWeek: z.number(),
  openInvites: z.number(),
  databaseBytes: z.number(),
  databaseLimitBytes: z.number(),
  serverStartedAt: z.string(),
});
export type Overview = z.infer<typeof overviewSchema>;

export const personSchema = z.object({
  id: z.string(),
  email: z.string(),
  displayName: z.string(),
  admin: z.boolean(),
  createdAt: z.string(),
  lastSeenAt: z.string().nullish(),
});
export type Person = z.infer<typeof personSchema>;
const peopleSchema = z.object({ items: z.array(personSchema), total: z.number() });

export const adminApi = {
  overview: (signal?: AbortSignal) => request('/admin/overview', { schema: overviewSchema, signal }),
  people: (q: string, signal?: AbortSignal) =>
    request(q ? `/admin/people?q=${encodeURIComponent(q)}` : '/admin/people', {
      schema: peopleSchema,
      signal,
    }),
};
