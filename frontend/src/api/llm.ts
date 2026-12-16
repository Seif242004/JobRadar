import { z } from 'zod';
import { request } from '@/lib/http/client';
import { qs } from './common';

/** llm-gateway via /api/llm/usage (→ /v1/usage; only the caller's own usage). */
export const usageSchema = z.object({
  from: z.string().nullish(),
  to: z.string().nullish(),
  /** One row per day, provider and purpose. */
  rows: z
    .array(
      z.object({
        day: z.string(),
        provider: z.string().nullish(),
        purpose: z.string().nullish(),
        calls: z.number(),
        inputTokens: z.number().default(0),
        outputTokens: z.number().default(0),
        costUsd: z.number().default(0),
      }),
    )
    .default([]),
  totalCostUsd: z.number().default(0),
  totalCalls: z.number().default(0),
  today: z
    .object({
      globalUsd: z.number().nullish(),
      userUsd: z.number().nullish(),
      userCalls: z.number().nullish(),
    })
    .nullish(),
  limits: z
    .object({
      globalDailyUsd: z.number().nullish(),
      userDailyUsd: z.number().nullish(),
      userDailyCalls: z.number().nullish(),
    })
    .nullish(),
});
export type Usage = z.infer<typeof usageSchema>;

export const llmApi = {
  usage: (days: number, signal?: AbortSignal) =>
    request(`/llm/usage${qs({ days })}`, { schema: usageSchema, signal }),
};
