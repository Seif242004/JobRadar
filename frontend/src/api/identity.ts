import { z } from 'zod';
import { cursorPage } from '@/api/common';
import { request } from '@/lib/http/client';
import { session } from '@/lib/http/session';

/** identity-service via /api/auth/** (public) and /api/users/** (JWT). */
export const tokensSchema = z.object({
  accessToken: z.string(),
  refreshToken: z.string(),
  expiresIn: z.number().optional(),
  tokenType: z.string().optional(),
});

/** UserResponse. */
export const userSchema = z.object({
  id: z.string(),
  email: z.string(),
  displayName: z.string().nullish(),
  roles: z.array(z.string()).default([]),
  createdAt: z.string().nullish(),
  lastLoginAt: z.string().nullish(),
});
export type User = z.infer<typeof userSchema>;

/** InviteResponse: one-time invite codes an admin hands out. */
export const inviteSchema = z.object({
  code: z.string(),
  email: z.string().nullish(),
  status: z.enum(['PENDING', 'USED', 'EXPIRED']),
  createdAt: z.string(),
  expiresAt: z.string(),
  usedAt: z.string().nullish(),
});
export type Invite = z.infer<typeof inviteSchema>;
const invitePageSchema = cursorPage(inviteSchema);

/** CreatedInviteResponse. */
const createdInviteSchema = z.object({
  code: z.string(),
  expiresAt: z.string(),
  email: z.string().nullish(),
});

export interface RegisterInput {
  /** Optional: the server accepts a blank code while open registration is on. */
  inviteCode?: string | undefined;
  email: string;
  password: string;
  displayName: string;
}

export const identityApi = {
  async login(email: string, password: string) {
    const tokens = await request('/auth/login', {
      method: 'POST',
      body: { email, password },
      schema: tokensSchema,
      auth: false,
    });
    session.set(tokens);
  },
  async register(input: RegisterInput) {
    const tokens = await request('/auth/register', {
      method: 'POST',
      body: input,
      schema: tokensSchema,
      auth: false,
    });
    session.set(tokens);
  },
  async logout() {
    const refreshToken = session.refreshToken;
    try {
      if (refreshToken)
        await request('/auth/logout', { method: 'POST', body: { refreshToken }, auth: false });
    } finally {
      session.clear();
    }
  },
  me: (signal?: AbortSignal) => request('/users/me', { schema: userSchema, signal }),
  updateMe: (patch: { displayName: string }) =>
    request('/users/me', { method: 'PATCH', body: patch, schema: userSchema }),
  invites: (cursor?: string, signal?: AbortSignal) =>
    request(cursor ? `/invites?cursor=${encodeURIComponent(cursor)}` : '/invites', {
      schema: invitePageSchema,
      signal,
    }),
  createInvite: (input: { email?: string | undefined; expiresInDays: number }) =>
    request('/invites', { method: 'POST', body: input, schema: createdInviteSchema }),
  revokeInvite: (code: string) => request(`/invites/${encodeURIComponent(code)}`, { method: 'DELETE' }),
  /** Changes the password; the server signs out every other session and returns a fresh pair for this one. */
  async changePassword(currentPassword: string, newPassword: string) {
    const tokens = await request('/users/me/password', {
      method: 'POST',
      body: { currentPassword, newPassword },
      schema: tokensSchema,
    });
    session.set(tokens);
  },
  /** Signs out every other device; this one goes on with a fresh pair. */
  async signOutOthers() {
    session.set(await request('/users/me/sign-out-others', { method: 'POST', schema: tokensSchema }));
  },
  async deleteMe() {
    await request('/users/me', { method: 'DELETE' });
    session.clear();
  },
};
