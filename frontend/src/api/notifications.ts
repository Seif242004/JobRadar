import { z } from 'zod';
import { openStream, request } from '@/lib/http/client';
import { cursorPage, qs } from './common';

/** notification-service via /api/notifications/** and /api/channels/**. */
export const notificationSchema = z.object({
  id: z.string(),
  kind: z.string(),
  title: z.string(),
  body: z.string().nullish(),
  deepLink: z.string().nullish(),
  postingId: z.string().nullish(),
  sentAt: z.string(),
  readAt: z.string().nullish(),
});
export type Notification = z.infer<typeof notificationSchema>;

export const notificationsPage = cursorPage(notificationSchema).extend({
  unreadCount: z.number().default(0),
});

export const CHANNEL_KINDS = ['NTFY', 'TELEGRAM', 'EMAIL', 'WEB_PUSH'] as const;
export const channelSchema = z.object({
  id: z.string(),
  kind: z.enum(CHANNEL_KINDS),
  target: z.string(),
  enabled: z.boolean(),
});
export type Channel = z.infer<typeof channelSchema>;

export const notificationPrefsSchema = z.object({
  quietHours: z.object({ start: z.string(), end: z.string() }).nullish(),
  timezone: z.string().default('Africa/Cairo'),
  applyNowMinFit: z.number().default(85),
});
export type NotificationPrefs = z.infer<typeof notificationPrefsSchema>;

export const notificationsApi = {
  list: (cursor?: string | null, signal?: AbortSignal) =>
    request(`/notifications${qs({ limit: 30, cursor })}`, { schema: notificationsPage, signal }),
  markRead: (id: string) => request(`/notifications/${id}/read`, { method: 'POST' }),
  markAllRead: () => request('/notifications/read-all', { method: 'POST' }),
  stream: (signal: AbortSignal) => openStream('/notifications/stream', { signal }),
  preferences: (signal?: AbortSignal) =>
    request('/notifications/preferences', { schema: notificationPrefsSchema, signal }),
  savePreferences: (prefs: NotificationPrefs) =>
    request('/notifications/preferences', { method: 'PUT', body: prefs, schema: notificationPrefsSchema }),

  channels: (signal?: AbortSignal) => request('/channels', { schema: z.array(channelSchema), signal }),
  addChannel: (input: Omit<Channel, 'id'>) =>
    request('/channels', { method: 'POST', body: input, schema: channelSchema }),
  updateChannel: (channel: Channel) =>
    request(`/channels/${channel.id}`, { method: 'PUT', body: channel, schema: channelSchema }),
  deleteChannel: (id: string) => request(`/channels/${id}`, { method: 'DELETE' }),
  testChannel: (id: string) => request(`/channels/${id}/test`, { method: 'POST' }),
};
