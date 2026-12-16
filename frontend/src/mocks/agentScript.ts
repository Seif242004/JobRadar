import type { AgentMessage } from '@/api/agent';
import { mockConfig } from './config';
import { db, nextId } from './db';
import { PDF_DRAFTS, toMatch } from './seed';
import { sleep, sseFrame } from './util';

/**
 * A scripted copilot: it streams a short lead-in, calls a tool, streams the tool result and then
 * writes a markdown answer. Which tool depends on the message and the conversation mode.
 */

interface Step {
  kind: 'text' | 'tool';
  text?: string;
  name?: string;
  args?: Record<string, unknown>;
  run?: () => { result: unknown; summary: string };
}

function topMatches(n: number) {
  return db.postings
    .filter((p) => !db.hidden.has(p.id))
    .map((p) => toMatch(p, db.saved, new Set()))
    .sort((a, b) => b.priority - a.priority)
    .slice(0, n);
}

function script(content: string, mode: string): Step[] {
  const lower = content.toLowerCase();
  if (mode === 'CV_BUILDER') {
    return [
      {
        kind: 'text',
        text: 'Thanks, that is enough to start. I will turn what you told me into bullets you can check.\n\n',
      },
      {
        kind: 'tool',
        name: 'draft_bullets',
        args: { section: 'PROJECTS', source: 'conversation' },
        run: () => {
          const drafts = PDF_DRAFTS.slice(0, 3).map((d) => ({
            ...d,
            id: nextId('drf'),
            source: 'COPILOT' as const,
          }));
          db.drafts.push(...drafts);
          return {
            result: { count: drafts.length, items: drafts },
            summary: `${String(drafts.length)} draft bullets`,
          };
        },
      },
      {
        kind: 'text',
        text: 'I drafted **3 bullets**. Each one starts with a verb and keeps your own numbers; I did not add any skill you did not mention.\n\nOpen the CV studio to confirm or edit them. Tell me about another project when you are ready.',
      },
    ];
  }
  if (/\b(apply|propose|application)\b/.test(lower)) {
    const best = topMatches(1)[0];
    return [
      {
        kind: 'text',
        text: 'I will queue the strongest fresh match for your review. Nothing is sent until you approve it.\n\n',
      },
      {
        kind: 'tool',
        name: 'propose_application',
        args: { postingId: best?.postingId ?? '' },
        run: () => {
          if (!best) return { result: { error: 'no match' }, summary: 'No match to propose' };
          const app = {
            id: nextId('app'),
            postingId: best.postingId,
            cvVersionId: null,
            channel: best.applyChannel ?? null,
            target: null,
            status: 'PROPOSED' as const,
            coverNote: best.reason ?? null,
            createdAt: new Date().toISOString(),
            updatedAt: null,
            approvedAt: null,
            sentAt: null,
            postingTitle: best.title,
            companyName: best.companyName,
            fitScore: best.fitScore ?? null,
            proposedBy: 'AGENT' as const,
          };
          db.applications.unshift(app);
          return {
            result: { applicationId: app.id, postingTitle: `${best.title} at ${best.companyName}` },
            summary: 'Proposed 1 application',
          };
        },
      },
      {
        kind: 'text',
        text: `Done. **${best?.title ?? 'The posting'}** at ${best?.companyName ?? 'the company'} is waiting in your review queue with a short note on why it fits.`,
      },
    ];
  }
  const items = topMatches(3);
  const lines = items
    .map(
      (m) =>
        `- **${m.title}** at ${m.companyName}, fit ${String(Math.round(m.fitScore ?? 0))}. ${m.reason ?? ''}`,
    )
    .join('\n');
  return [
    { kind: 'text', text: 'Let me check your freshest matches first.\n\n' },
    {
      kind: 'tool',
      name: 'search_postings',
      args: { query: content.slice(0, 60), band: 'HOT', limit: 3 },
      run: () => ({
        result: {
          items: items.map((m) => ({
            postingId: m.postingId,
            title: m.title,
            companyName: m.companyName,
            fitScore: m.fitScore,
            ageMinutes: Math.round(m.ageMinutes),
          })),
        },
        summary: `${String(items.length)} results`,
      }),
    },
    {
      kind: 'text',
      text: `Here are the three I would look at today:\n\n${lines}\n\nThe first one is the freshest. Want me to propose an application for it?`,
    },
  ];
}

/** Splits text into small chunks the way a model streams tokens. */
function chunks(text: string): string[] {
  return text.match(/\S+\s*|\s+/g) ?? [];
}

export function agentReply(
  conversationId: string,
  content: string,
  signal: AbortSignal,
): ReadableStream<Uint8Array> {
  const enc = new TextEncoder();
  const convo = db.conversations.get(conversationId);
  const mode = convo?.summary.mode ?? 'DEFAULT';
  const steps = script(content, mode);
  const now = new Date().toISOString();
  convo?.messages.push({
    id: nextId('msg'),
    role: 'user',
    content,
    toolCalls: [],
    toolResults: [],
    createdAt: now,
  });
  if (convo?.messages.length === 1) convo.summary.title = content.slice(0, 60);

  const reply: AgentMessage = {
    id: nextId('msg'),
    role: 'assistant',
    content: '',
    toolCalls: [],
    toolResults: [],
    createdAt: now,
  };

  return new ReadableStream<Uint8Array>({
    async start(controller) {
      const send = (event: string, data: unknown) => {
        controller.enqueue(enc.encode(sseFrame(event, data)));
      };
      try {
        controller.enqueue(enc.encode(': stream open\n\n'));
        let call = 0;
        for (const step of steps) {
          if (step.kind === 'text' && step.text) {
            for (const c of chunks(step.text)) {
              await sleep(mockConfig.tokenDelayMs, signal);
              reply.content += c;
              send('token', { text: c });
            }
          } else if (step.kind === 'tool' && step.name && step.run) {
            call += 1;
            const id = `call-${String(call)}`;
            const toolCall = { id, name: step.name, arguments: step.args ?? {} };
            reply.toolCalls.push(toolCall);
            send('tool_call', toolCall);
            await sleep(mockConfig.tokenDelayMs * 20, signal);
            const { result, summary } = step.run();
            const toolResult = { id, name: step.name, ok: true, result, summary };
            reply.toolResults.push(toolResult);
            send('tool_result', toolResult);
          }
        }
        convo?.messages.push(reply);
        if (convo) convo.summary.updatedAt = new Date().toISOString();
        send('done', { messageId: reply.id });
        controller.close();
      } catch {
        // Aborted by the client: keep what was streamed so a reload shows the partial answer.
        if (reply.content || reply.toolCalls.length) convo?.messages.push(reply);
        try {
          controller.close();
        } catch {
          /* already closed */
        }
      }
    },
  });
}
