import { useQueryClient } from '@tanstack/react-query';
import { useCallback, useEffect, useRef, useState } from 'react';
import { agentApi, streamEventSchemas } from '@/api/agent';
import { qk } from '@/api/queryKeys';
import { copilot as copilotText } from '@/i18n/copilot';
import { fmt } from '@/i18n/fmt';
import { messageOf } from '@/lib/http/errors';
import { readSse } from '@/lib/sse';
import { applyToken, applyToolCall, applyToolResult, type ChatTurn } from './chatModel';

/**
 * Sends a message and streams the agent's answer. Owns the AbortController behind the stop
 * button; aborting cancels the fetch, which closes the SSE stream server-side too.
 */
export function useAgentChat(initial: ChatTurn[]) {
  const queryClient = useQueryClient();
  const [turns, setTurns] = useState<ChatTurn[]>(initial);
  const [streaming, setStreaming] = useState(false);
  const controller = useRef<AbortController | null>(null);
  // Set synchronously when a send starts, so a conversation (re)load mid-stream cannot wipe it.
  const busy = useRef(false);
  const turnsRef = useRef(turns);
  useEffect(() => {
    turnsRef.current = turns;
  }, [turns]);

  useEffect(() => {
    if (!busy.current) setTurns(initial);
  }, [initial]);
  useEffect(() => () => controller.current?.abort(), []);

  const updateLast = (fn: (t: ChatTurn) => ChatTurn) => {
    setTurns((ts) => {
      const last = ts[ts.length - 1];
      return last?.role === 'assistant' ? [...ts.slice(0, -1), fn(last)] : ts;
    });
  };

  const send = useCallback(
    async (conversationId: string, content: string, context?: { postingId?: string }) => {
      const abort = new AbortController();
      controller.current = abort;
      busy.current = true;
      const now = Date.now();
      setTurns((ts) => [
        ...ts,
        { id: `u-${now}`, role: 'user', parts: [{ type: 'text', text: content }], status: 'done' },
        { id: `a-${now}`, role: 'assistant', parts: [], status: 'streaming' },
      ]);
      setStreaming(true);
      try {
        const stream = await agentApi.send(conversationId, { content, context }, abort.signal);
        for await (const event of readSse(stream, abort.signal)) {
          let data: unknown;
          try {
            data = JSON.parse(event.data);
          } catch {
            continue;
          }
          if (event.event === 'token') {
            const p = streamEventSchemas.token.safeParse(data);
            if (p.success) updateLast((t) => applyToken(t, p.data.text));
          } else if (event.event === 'tool_call') {
            const p = streamEventSchemas.tool_call.safeParse(data);
            if (p.success) updateLast((t) => applyToolCall(t, p.data));
          } else if (event.event === 'tool_result') {
            const p = streamEventSchemas.tool_result.safeParse(data);
            if (p.success) {
              updateLast((t) => applyToolResult(t, p.data));
              // Tools change server state: keep the rest of the app in step.
              if (p.data.name === 'propose_application')
                void queryClient.invalidateQueries({ queryKey: qk.applications.all });
              if (p.data.name === 'tailor_cv') void queryClient.invalidateQueries({ queryKey: qk.cv.all });
              if (p.data.name === 'draft_bullets') {
                void queryClient.invalidateQueries({ queryKey: qk.drafts });
                void queryClient.invalidateQueries({ queryKey: qk.profile, exact: true });
              }
              if (p.data.name === 'suggest_bullet_improvements')
                void queryClient.invalidateQueries({ queryKey: qk.suggestions });
              if (p.data.name === 'record_feedback')
                void queryClient.invalidateQueries({ queryKey: qk.matches.all });
            }
          } else if (event.event === 'done') {
            const p = streamEventSchemas.done.safeParse(data);
            const status = p.success ? p.data.status : null;
            // The run ended early: say why, so a half answer is not mistaken for a full one.
            const note =
              status === 'MAX_STEPS'
                ? copilotText.maxSteps
                : status === 'BUDGET_EXCEEDED'
                  ? copilotText.budgetExceeded
                  : undefined;
            updateLast((t) => ({ ...t, status: 'done', ...(note ? { note } : {}) }));
          } else if (event.event === 'error') {
            const p = streamEventSchemas.error.safeParse(data);
            const detail = p.success ? (p.data.detail ?? p.data.title ?? '') : '';
            // A server without an AI key and a model that does not answer are told apart: only one passes.
            const type = p.success ? (p.data.type ?? '') : '';
            const noModel = type.includes('no-model-set-up');
            const busyModel = /no-provider-available|gateway-unreachable/.test(type);
            updateLast((t) => ({
              ...t,
              status: 'error',
              error: noModel
                ? copilotText.noModel
                : busyModel
                  ? copilotText.modelBusy
                  : fmt(copilotText.error, { detail }),
            }));
          }
        }
        updateLast((t) =>
          t.status === 'streaming' ? { ...t, status: abort.signal.aborted ? 'stopped' : 'done' } : t,
        );
      } catch (error) {
        if (abort.signal.aborted) updateLast((t) => ({ ...t, status: 'stopped' }));
        else
          updateLast((t) => ({
            ...t,
            status: 'error',
            error: fmt(copilotText.error, { detail: messageOf(error) }),
          }));
      } finally {
        setStreaming(false);
        busy.current = false;
        controller.current = null;
        void queryClient.invalidateQueries({ queryKey: qk.agent.list });
      }
    },
    [queryClient],
  );

  /** Asks the last question again in place of the answer that failed or was stopped. */
  const retry = useCallback(
    async (conversationId: string, context?: { postingId?: string }) => {
      const at = turnsRef.current.findLastIndex((t) => t.role === 'user');
      const asked = turnsRef.current[at]?.parts[0];
      if (asked?.type !== 'text') return;
      setTurns((ts) => ts.slice(0, at));
      await send(conversationId, asked.text, context);
    },
    [send],
  );

  const stop = useCallback(() => {
    controller.current?.abort();
  }, []);

  return { turns, streaming, send, retry, stop };
}
