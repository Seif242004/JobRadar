import { z } from 'zod';
import { request } from '@/lib/http/client';
import { qs } from './common';

/** llm-gateway via /api/llm/usage (only the caller's own usage). */
export const usageSchema = z.object({
  days: z.array(
    z.object({
      date: z.string(),
      calls: z.number(),
      inputTokens: z.number(),
      outputTokens: z.number(),
      costUsd: z.number(),
    }),
  ),
  byPurpose: z.array(z.object({ purpose: z.string(), calls: z.number(), costUsd: z.number() })).default([]),
  budget: z
    .object({
      dailyUsd: z.number(),
      dailyCalls: z.number(),
      usedTodayUsd: z.number(),
      usedTodayCalls: z.number(),
    })
    .nullish(),
});
export type Usage = z.infer<typeof usageSchema>;

export const llmApi = {
  usage: (days: number, signal?: AbortSignal) =>
    request(`/llm/usage${qs({ days })}`, { schema: usageSchema, signal }),
};
