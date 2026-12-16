import { describe, expect, it } from 'vitest';
import { applyToken, applyToolCall, applyToolResult, turnsFromMessages, type ChatTurn } from './chatModel';

const empty = (): ChatTurn => ({ id: 't1', role: 'assistant', parts: [], status: 'streaming' });

describe('chat model', () => {
  it('merges streamed tokens into one text part until a tool call interrupts', () => {
    let turn = empty();
    turn = applyToken(turn, 'Let me ');
    turn = applyToken(turn, 'check.');
    turn = applyToolCall(turn, { id: 'c1', name: 'search_postings', arguments: {} });
    turn = applyToken(turn, 'Done');
    expect(turn.parts.map((p) => p.type)).toEqual(['text', 'tool', 'text']);
    expect(turn.parts[0]).toMatchObject({ text: 'Let me check.' });
  });

  it('attaches a tool result to its call by id', () => {
    let turn = applyToolCall(empty(), { id: 'c1', name: 'search_postings', arguments: {} });
    turn = applyToolResult(turn, { id: 'c1', name: 'search_postings', ok: true, result: { items: [] } });
    expect(turn.parts).toHaveLength(1);
    expect(turn.parts[0]).toMatchObject({ type: 'tool', result: { id: 'c1' } });
  });

  it('keeps an orphan tool result visible', () => {
    const turn = applyToolResult(empty(), { id: 'x', name: 'tailor_cv', ok: true, result: {} });
    expect(turn.parts[0]).toMatchObject({ type: 'tool', call: { id: 'x', name: 'tailor_cv' } });
  });

  it('rebuilds turns from stored messages', () => {
    const turns = turnsFromMessages([
      {
        id: 'm1',
        role: 'user',
        content: 'hi',
        toolCalls: [],
        toolResults: [],
        createdAt: '2026-12-01T10:00:00Z',
      },
      {
        id: 'm2',
        role: 'assistant',
        content: 'Here.',
        toolCalls: [{ id: 'c1', name: 'list_matches', arguments: {} }],
        toolResults: [{ id: 'c1', name: 'list_matches', ok: true, result: {} }],
        createdAt: '2026-12-01T10:00:01Z',
      },
    ]);
    expect(turns.map((t) => t.role)).toEqual(['user', 'assistant']);
    expect(turns[1]?.parts.some((p) => p.type === 'tool')).toBe(true);
  });
});
