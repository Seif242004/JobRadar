import { z } from 'zod';
import { openStream, request } from '@/lib/http/client';

/** agent-service via /api/agent/** (→ /conversations/**). */
export const toolCallSchema = z.object({
  id: z.string(),
  name: z.string(),
  arguments: z.record(z.string(), z.unknown()).default({}),
});
export type ToolCall = z.infer<typeof toolCallSchema>;

export const toolResultSchema = z.object({
  id: z.string(),
  name: z.string(),
  ok: z.boolean().default(true),
  result: z.unknown(),
  summary: z.string().nullish(),
});
export type ToolResult = z.infer<typeof toolResultSchema>;

export const messageSchema = z.object({
  id: z.string(),
  role: z.enum(['user', 'assistant', 'tool', 'system']),
  content: z.string().default(''),
  toolCalls: z.array(toolCallSchema).default([]),
  toolResults: z.array(toolResultSchema).default([]),
  createdAt: z.string(),
});
export type AgentMessage = z.infer<typeof messageSchema>;

export const AGENT_MODES = ['DEFAULT', 'CV_BUILDER'] as const;
export type AgentMode = (typeof AGENT_MODES)[number];

export const conversationSummarySchema = z.object({
  id: z.string(),
  title: z.string(),
  mode: z.enum(AGENT_MODES).default('DEFAULT'),
  createdAt: z.string(),
  updatedAt: z.string().nullish(),
});
export type ConversationSummary = z.infer<typeof conversationSummarySchema>;

export const conversationSchema = conversationSummarySchema.extend({
  messages: z.array(messageSchema).default([]),
});
export type Conversation = z.infer<typeof conversationSchema>;

/** Payloads of the typed SSE events the agent streams. */
export const streamEventSchemas = {
  token: z.object({ text: z.string() }),
  tool_call: toolCallSchema,
  tool_result: toolResultSchema,
  done: z.object({ messageId: z.string().nullish(), runId: z.string().nullish() }).loose(),
  error: z.object({ title: z.string().nullish(), detail: z.string().nullish() }).loose(),
};

export const agentApi = {
  list: (signal?: AbortSignal) =>
    request('/agent', { schema: z.object({ items: z.array(conversationSummarySchema) }), signal }),
  create: (input: { title?: string; mode?: AgentMode }) =>
    request('/agent', { method: 'POST', body: input, schema: conversationSummarySchema }),
  get: (id: string, signal?: AbortSignal) => request(`/agent/${id}`, { schema: conversationSchema, signal }),
  remove: (id: string) => request(`/agent/${id}`, { method: 'DELETE' }),
  send: (id: string, body: { content: string; context?: { postingId?: string } }, signal: AbortSignal) =>
    openStream(`/agent/${id}/messages`, { method: 'POST', body, signal }),
};
