import { z } from 'zod';
import { openStream, request } from '@/lib/http/client';
import { cursorPage, qs } from './common';

/** agent-service via /api/agent/** (the gateway rewrites to /conversations/**). */
export const toolCallSchema = z.object({
  id: z.string(),
  name: z.string(),
  arguments: z
    .record(z.string(), z.unknown())
    .nullish()
    .transform((a) => a ?? {}),
});
export type ToolCall = z.infer<typeof toolCallSchema>;

export const toolResultSchema = z.object({
  id: z.string(),
  name: z.string(),
  ok: z.boolean().default(true),
  summary: z.string().nullish(),
  result: z.unknown(),
});
export type ToolResult = z.infer<typeof toolResultSchema>;

export const messageSchema = z.object({
  id: z.string(),
  role: z.enum(['user', 'assistant']),
  content: z
    .string()
    .nullish()
    .transform((c) => c ?? ''),
  toolCalls: z.array(toolCallSchema).default([]),
  toolResults: z.array(toolResultSchema).default([]),
  runId: z.string().nullish(),
  createdAt: z.string(),
});
export type AgentMessage = z.infer<typeof messageSchema>;

export const AGENT_MODES = ['GENERAL', 'CV_BUILDER'] as const;
export type AgentMode = (typeof AGENT_MODES)[number];
/** The service answers GENERAL; DEFAULT is the alias older clients send. */
const modeSchema = z
  .string()
  .default('GENERAL')
  .transform((m): AgentMode => (m === 'CV_BUILDER' ? 'CV_BUILDER' : 'GENERAL'));

export const conversationSummarySchema = z.object({
  id: z.string(),
  title: z
    .string()
    .nullish()
    .transform((t) => t ?? ''),
  mode: modeSchema,
  createdAt: z.string(),
  updatedAt: z.string().nullish(),
});
export type ConversationSummary = z.infer<typeof conversationSummarySchema>;

export const conversationSchema = conversationSummarySchema.extend({
  messages: z.array(messageSchema).default([]),
});
export type Conversation = z.infer<typeof conversationSchema>;

export const conversationsPage = cursorPage(conversationSummarySchema);

/** Payloads of the typed SSE events the agent streams. */
export const streamEventSchemas = {
  token: z.object({ text: z.string() }),
  tool_call: toolCallSchema,
  tool_result: toolResultSchema,
  done: z
    .object({
      messageId: z.string().nullish(),
      runId: z.string().nullish(),
      /** COMPLETED, MAX_STEPS or BUDGET_EXCEEDED. */
      status: z.string().nullish(),
      usage: z
        .object({
          inputTokens: z.number().nullish(),
          outputTokens: z.number().nullish(),
          costUsd: z.number().nullish(),
          steps: z.number().nullish(),
        })
        .nullish(),
    })
    .loose(),
  /** A flat problem detail. */
  error: z
    .object({
      type: z.string().nullish(),
      title: z.string().nullish(),
      status: z.number().nullish(),
      detail: z.string().nullish(),
      runId: z.string().nullish(),
    })
    .loose(),
};

export const agentApi = {
  list: (signal?: AbortSignal) =>
    request(`/agent${qs({ limit: 50 })}`, { schema: conversationsPage, signal }),
  create: (input: { title?: string; mode?: AgentMode }) =>
    request('/agent', { method: 'POST', body: input, schema: conversationSummarySchema }),
  get: (id: string, signal?: AbortSignal) =>
    request(`/agent/${encodeURIComponent(id)}`, { schema: conversationSchema, signal }),
  remove: (id: string) => request(`/agent/${encodeURIComponent(id)}`, { method: 'DELETE' }),
  send: (id: string, body: { content: string; context?: { postingId?: string } }, signal: AbortSignal) =>
    openStream(`/agent/${encodeURIComponent(id)}/messages`, { method: 'POST', body, signal }),
};
