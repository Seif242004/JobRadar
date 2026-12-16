import type { AgentMessage, ToolCall, ToolResult } from '@/api/agent';

/** A chat turn as the UI renders it: text and tool activity interleaved in arrival order. */
export type Part = { type: 'text'; text: string } | { type: 'tool'; call: ToolCall; result?: ToolResult };

export interface ChatTurn {
  id: string;
  role: 'user' | 'assistant';
  parts: Part[];
  status: 'streaming' | 'done' | 'stopped' | 'error';
  error?: string;
  /** Why a finished run stopped short (step or budget limit). */
  note?: string;
}

/** Folds one streamed event into the assistant turn being built. Pure, so it is unit-testable. */
export function applyToken(turn: ChatTurn, text: string): ChatTurn {
  const parts = [...turn.parts];
  const last = parts[parts.length - 1];
  if (last?.type === 'text') parts[parts.length - 1] = { type: 'text', text: last.text + text };
  else parts.push({ type: 'text', text });
  return { ...turn, parts };
}

export function applyToolCall(turn: ChatTurn, call: ToolCall): ChatTurn {
  return { ...turn, parts: [...turn.parts, { type: 'tool', call }] };
}

export function applyToolResult(turn: ChatTurn, result: ToolResult): ChatTurn {
  const matched = turn.parts.some((p) => p.type === 'tool' && p.call.id === result.id);
  const parts = turn.parts.map((p) => (p.type === 'tool' && p.call.id === result.id ? { ...p, result } : p));
  // A result without a preceding call (should not happen) still shows up.
  if (!matched)
    parts.push({ type: 'tool', call: { id: result.id, name: result.name, arguments: {} }, result });
  return { ...turn, parts };
}

/** Converts stored messages into turns; tool messages fold into the assistant turn before them. */
export function turnsFromMessages(messages: AgentMessage[]): ChatTurn[] {
  const turns: ChatTurn[] = [];
  for (const m of messages) {
    if (m.role === 'user') {
      turns.push({ id: m.id, role: 'user', parts: [{ type: 'text', text: m.content }], status: 'done' });
    } else {
      const parts: Part[] = m.toolCalls.map((call) => {
        const result = m.toolResults.find((r) => r.id === call.id);
        return result ? { type: 'tool', call, result } : { type: 'tool', call };
      });
      if (m.content) parts.push({ type: 'text', text: m.content });
      turns.push({ id: m.id, role: 'assistant', parts, status: 'done' });
    }
  }
  return turns;
}
