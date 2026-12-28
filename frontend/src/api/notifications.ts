import { z } from 'zod';
import { openStream, request } from '@/lib/http/client';
import { cursorPage, qs } from './common';

/** notification-service via /api/notifications/** and /api/channels/**. */
export const NOTIFICATION_KINDS = [
  'APPLY_NOW',
  'MATCH',
  'WARM_BATCH',
  'SAVED_CLOSING',
  'INTERVIEW',
  'DIGEST',
  'PROPOSED',
  'SENT',
  'REPLY',
  'STATUS_CHANGED',
  'FOLLOW_UP',
] as const;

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
export type ChannelKind = (typeof CHANNEL_KINDS)[number];
/** Kinds added by typing a target. Telegram binds through the bot; Web Push subscribes this browser. */
export const TYPED_CHANNEL_KINDS = ['NTFY', 'EMAIL'] as const;

export const channelSchema = z.object({
  id: z.string(),
  kind: z.enum(CHANNEL_KINDS),
  /** For Web Push only the push service host is shown. */
  target: z.string(),
  enabled: z.boolean(),
  disabledReason: z.string().nullish(),
  createdAt: z.string().nullish(),
});
export type Channel = z.infer<typeof channelSchema>;

export interface ChannelInput {
  kind: ChannelKind;
  target: string;
  enabled?: boolean;
  /** Web Push subscription keys. */
  keys?: { p256dh: string; auth: string };
}

export const notificationPrefsSchema = z.object({
  quietHours: z.object({ start: z.string(), end: z.string() }).nullish(),
  timezone: z.string().nullish(),
  /** 50-100. */
  applyNowMinFit: z.number().default(85),
  /** 0-100 pushes a day. */
  dailyPushCap: z.number().default(10),
  digestEnabled: z.boolean().default(true),
  /** "HH:mm". */
  digestTime: z.string().default('08:00'),
  channels: z.partialRecord(z.enum(CHANNEL_KINDS), z.boolean()).default({}),
  /** The account email digests go to (read-only). */
  email: z.string().nullish(),
});
export type NotificationPrefs = z.infer<typeof notificationPrefsSchema>;

export const telegramBindSchema = z.object({
  code: z.string(),
  /** https://t.me/<bot>?start=<code> */
  link: z.string().nullish(),
  status: z.enum(['PENDING', 'BOUND', 'EXPIRED']),
  expiresAt: z.string().nullish(),
  channelId: z.string().nullish(),
});
export type TelegramBind = z.infer<typeof telegramBindSchema>;

export const notificationsApi = {
  list: (cursor?: string | null, signal?: AbortSignal) =>
    request(`/notifications${qs({ limit: 30, cursor })}`, { schema: notificationsPage, signal }),
  unreadCount: (signal?: AbortSignal) =>
    request('/notifications/unread-count', { schema: z.object({ count: z.number() }), signal }),
  markRead: (id: string) => request(`/notifications/${encodeURIComponent(id)}/read`, { method: 'POST' }),
  markAllRead: () => request('/notifications/read-all', { method: 'POST' }),
  stream: (signal: AbortSignal) => openStream('/notifications/stream', { signal }),
  preferences: (signal?: AbortSignal) =>
    request('/notifications/preferences', { schema: notificationPrefsSchema, signal }),
  savePreferences: ({ email: _email, ...prefs }: NotificationPrefs) =>
    request('/notifications/preferences', { method: 'PUT', body: prefs, schema: notificationPrefsSchema }),

  channels: (signal?: AbortSignal) => request('/channels', { schema: z.array(channelSchema), signal }),
  addChannel: (input: ChannelInput) =>
    request('/channels', { method: 'POST', body: input, schema: channelSchema }),
  updateChannel: (channel: Pick<Channel, 'id' | 'target' | 'enabled'>) =>
    request(`/channels/${encodeURIComponent(channel.id)}`, {
      method: 'PUT',
      body: { target: channel.target, enabled: channel.enabled },
      schema: channelSchema,
    }),
  deleteChannel: (id: string) => request(`/channels/${encodeURIComponent(id)}`, { method: 'DELETE' }),
  testChannel: (id: string) => request(`/channels/${encodeURIComponent(id)}/test`, { method: 'POST' }),

  /** Starts a Telegram link: the user opens the t.me link and presses Start in the bot. */
  telegramBind: () => request('/channels/telegram/bind', { method: 'POST', schema: telegramBindSchema }),
  telegramBindStatus: (code: string, signal?: AbortSignal) =>
    request(`/channels/telegram/bind/${encodeURIComponent(code)}`, { schema: telegramBindSchema, signal }),
  webPushKey: (signal?: AbortSignal) =>
    request('/channels/web-push/key', { schema: z.object({ publicKey: z.string() }), signal }),
};
