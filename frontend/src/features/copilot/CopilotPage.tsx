import { useFieldWords } from '@/features/onboarding/useFieldWords';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  useCallback,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
  type KeyboardEvent,
} from 'react';
import { Link, NavLink, useNavigate, useParams, useSearchParams } from 'react-router';
import { agentApi, type AgentMode, type Conversation, type ConversationSummary } from '@/api/agent';
import { ingestionApi } from '@/api/ingestion';
import { qk } from '@/api/queryKeys';
import { Logo } from '@/components/domain/Logo';
import { Button, IconButton } from '@/components/ui/Button';
import { ErrorState } from '@/components/ui/ErrorState';
import { Icon } from '@/components/ui/Icon';
import { Sheet } from '@/components/ui/Sheet';
import { Skeleton } from '@/components/ui/Skeleton';
import { useToast } from '@/components/ui/toastContext';
import { useAiConsent } from '@/features/ai/useAiConsent';
import { useProfile } from '@/features/matches/useProfile';
import { ai } from '@/i18n/ai';
import { en } from '@/i18n/en';
import { copilot as copilotText } from '@/i18n/copilot';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';
import { useDraft } from '@/lib/useDraft';
import { messageOf } from '@/lib/http/errors';
import { formatAgeSince } from '@/lib/time';
import { putBack, useUndoable } from '@/lib/useUndoable';
import { turnsFromMessages, type ChatTurn } from './chatModel';
import { Markdown } from './Markdown';
import { ToolCard } from './ToolCard';
import { useAgentChat } from './useAgentChat';

const t = copilotText;
const EMPTY: ChatTurn[] = [];
const turnAction =
  'inline-flex min-h-8 items-center gap-1.5 rounded-sm px-2 text-sm text-ink-3 hover:bg-raised hover:text-ink pointer-coarse:min-h-11';

export function CopilotPage() {
  const words = useFieldWords();
  const { conversationId } = useParams();
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const toast = useToast();
  const postingId = params.get('postingId') ?? undefined;
  // This page has no Page frame, so it names the tab itself like the others do.
  useEffect(() => {
    document.title = `${t.title} · ${en.app.titleSuffix}`;
  }, []);
  const requestedMode: AgentMode = params.get('mode') === 'cv-builder' ? 'CV_BUILDER' : 'GENERAL';

  const list = useQuery({ queryKey: qk.agent.list, queryFn: ({ signal }) => agentApi.list(signal) });
  const conversation = useQuery({
    queryKey: qk.agent.detail(conversationId ?? ''),
    queryFn: ({ signal }) => agentApi.get(conversationId ?? '', signal),
    enabled: Boolean(conversationId),
  });
  const posting = useQuery({
    queryKey: qk.posting(postingId ?? ''),
    queryFn: ({ signal }) => ingestionApi.posting(postingId ?? '', signal),
    enabled: Boolean(postingId),
  });
  const mode = conversation.data?.mode ?? requestedMode;

  const initial = useMemo(
    () => (conversation.data ? turnsFromMessages(conversation.data.messages) : EMPTY),
    [conversation.data],
  );
  const { turns, streaming, send, retry, stop } = useAgentChat(initial);
  // Kept while looking something up on another page, and through a reload.
  const [draft, setDraft] = useDraft('copilot', () => '');
  const scroller = useRef<HTMLDivElement>(null);
  // Follow the answer as it is written, unless the person scrolled up to read something.
  const following = useRef(true);
  const [chatsOpen, setChatsOpen] = useState(false);
  const closeChats = useCallback(() => {
    setChatsOpen(false);
  }, []);
  const profile = useProfile();
  const consent = useAiConsent();
  const input = useRef<HTMLTextAreaElement>(null);

  // Switching conversations stops any answer still streaming into the old one. Moving from a new
  // chat to the address of the conversation it just created is not a switch: stopping there cut
  // off every first answer.
  const createdRef = useRef<string | null>(null);
  const shown = useRef(conversationId);
  useEffect(() => {
    const from = shown.current;
    shown.current = conversationId;
    if (from === conversationId) return;
    if (from === undefined && conversationId === createdRef.current) return;
    stop();
  }, [conversationId, stop]);
  useEffect(() => stop, [stop]);
  useLayoutEffect(() => {
    const box = scroller.current;
    if (box && following.current) box.scrollTop = box.scrollHeight;
  }, [turns]);

  const remove = useMutation({
    mutationFn: (id: string) => agentApi.remove(id),
    onSettled: () => void queryClient.invalidateQueries({ queryKey: qk.agent.list }),
    onError: (e) => toast.show(messageOf(e), 'error'),
  });
  const undoable = useUndoable();
  type Page = { items: ConversationSummary[] } & Record<string, unknown>;
  const deleteConversation = (c: ConversationSummary, at: number) => {
    const edit = (fn: (items: ConversationSummary[]) => ConversationSummary[]) =>
      queryClient.setQueryData<Page>(qk.agent.list, (old) => (old ? { ...old, items: fn(old.items) } : old));
    undoable({
      message: t.chatDeleted,
      apply: () => {
        edit((items) => items.filter((x) => x.id !== c.id));
        if (c.id === conversationId) void navigate('/copilot');
      },
      revert: () => edit((items) => putBack(items, c, at)),
      commit: () => remove.mutate(c.id),
    });
  };

  const submit = async (text: string) => {
    const content = text.trim();
    if (!content || streaming) return;
    setDraft('');
    following.current = true;
    let id = conversationId;
    if (!id) {
      try {
        const created = await agentApi.create({ title: content.slice(0, 60), mode: requestedMode });
        id = created.id;
        createdRef.current = id;
        queryClient.setQueryData<Conversation>(qk.agent.detail(id), { ...created, messages: [] });
        void navigate(`/copilot/${id}${postingId ? `?postingId=${encodeURIComponent(postingId)}` : ''}`, {
          preventScrollReset: true,
          replace: true,
        });
      } catch (error) {
        toast.show(messageOf(error), 'error');
        setDraft(content);
        return;
      }
    }
    await send(id, content, postingId ? { postingId } : undefined);
    input.current?.focus();
  };

  const onKeyDown = (e: KeyboardEvent<HTMLTextAreaElement>) => {
    if (e.key === 'Enter' && !e.shiftKey && !e.nativeEvent.isComposing) {
      e.preventDefault();
      void submit(draft);
    }
  };

  const track = profile.data?.tracks[0]?.name;
  const suggestions =
    mode === 'CV_BUILDER'
      ? words.aboutMe
      : postingId
        ? t.jobSuggestions
        : [track ? fmt(t.suggestTrack, { track }) : t.suggestToday, ...t.suggestions];
  const newChat = () => {
    stop();
    setChatsOpen(false);
    void navigate('/copilot');
  };
  const chats = (
    <ul className="flex flex-col gap-0.5">
      {list.isPending ? (
        <li className="flex flex-col gap-2 px-2">
          <Skeleton className="h-8" />
          <Skeleton className="h-8" />
        </li>
      ) : list.isError && !list.data ? (
        <li>
          <ErrorState error={list.error} onRetry={() => void list.refetch()} />
        </li>
      ) : list.data.items.length ? (
        list.data.items.map((c, i) => (
          <li key={c.id} className="group relative">
            <NavLink
              to={`/copilot/${c.id}`}
              onClick={closeChats}
              className={({ isActive }) =>
                cn(
                  'block rounded-sm py-2 pr-11 pl-3 text-sm',
                  isActive ? 'bg-accent-soft text-ink' : 'text-ink-2 hover:bg-raised hover:text-ink',
                )
              }
            >
              <span dir="auto" className="block truncate">
                {c.title}
              </span>
              <span className="block text-xs text-ink-3">
                {c.mode === 'CV_BUILDER' && <span className="mr-2">{t.cvBuilderMode}</span>}
                {formatAgeSince(c.updatedAt ?? c.createdAt)}
              </span>
            </NavLink>
            <IconButton
              icon="trash"
              size="sm"
              label={t.deleteChat}
              className="absolute top-1.5 right-0 lg:opacity-0 lg:group-focus-within:opacity-100 lg:group-hover:opacity-100"
              onClick={() => {
                setChatsOpen(false);
                deleteConversation(c, i);
              }}
            />
          </li>
        ))
      ) : (
        <li className="px-3 text-sm text-ink-3">{t.noConversations}</li>
      )}
    </ul>
  );

  return (
    <div className="mx-auto flex h-[calc(100dvh-var(--chrome-h,3.5rem)-4.5rem-env(safe-area-inset-bottom)-var(--vv-lift,0px))] w-full max-w-7xl md:h-[calc(100dvh-var(--chrome-h,3.5rem))]">
      <aside
        aria-label={t.conversations}
        className="hidden w-64 shrink-0 flex-col border-r border-line lg:flex"
      >
        <div className="p-3">
          <Button className="w-full" icon="plus" onClick={newChat}>
            {t.newChat}
          </Button>
        </div>
        <h2 className="px-4 pb-2 text-sm font-medium text-ink-3">{t.conversations}</h2>
        <div className="flex-1 overflow-y-auto px-2 pb-3">{chats}</div>
      </aside>

      <section aria-label={t.title} className="flex min-w-0 flex-1 flex-col">
        <div className="flex items-center gap-3 border-b border-line px-4 py-3 md:px-6">
          <h1 dir="auto" className="min-w-0 flex-1 truncate text-lg font-semibold">
            {conversation.data?.title.trim() ? conversation.data.title : t.title}
          </h1>
          {mode === 'CV_BUILDER' && (
            <span className="shrink-0 text-sm text-accent-strong">{t.cvBuilderMode}</span>
          )}
          {/* Earlier chats are beside the page on a computer; a phone opens them from here. */}
          <div className="-mr-2 flex shrink-0 items-center lg:hidden">
            <Button
              size="sm"
              variant="ghost"
              icon="chat"
              aria-haspopup="dialog"
              onClick={() => {
                setChatsOpen(true);
              }}
            >
              {t.chats}
            </Button>
            <Button size="sm" variant="ghost" icon="plus" onClick={newChat}>
              {t.newChatShort}
            </Button>
          </div>
        </div>
        <Sheet open={chatsOpen} onClose={closeChats} title={t.conversations}>
          {chats}
        </Sheet>

        {posting.data && (
          <p className="border-b border-line bg-raised px-4 py-2 text-sm text-ink-2 md:px-6">
            {t.aboutPosting}:{' '}
            <Link
              to={`/postings/${posting.data.id}`}
              className="font-medium text-ink underline-offset-2 hover:underline"
            >
              {posting.data.title}
            </Link>
            {posting.data.companyName && `, ${posting.data.companyName}`}
          </p>
        )}

        <div
          ref={scroller}
          onScroll={(e) => {
            const box = e.currentTarget;
            following.current = box.scrollHeight - box.scrollTop - box.clientHeight < 80;
          }}
          className="flex-1 overflow-y-auto overscroll-contain px-4 py-4 sm:py-6 md:px-6"
        >
          {conversation.isError ? (
            <ErrorState error={conversation.error} onRetry={() => void conversation.refetch()} />
          ) : conversationId && conversation.isPending ? (
            <div className="flex flex-col gap-4">
              <Skeleton className="h-10 w-2/3 self-end" />
              <Skeleton className="h-24 w-5/6" />
            </div>
          ) : turns.length === 0 ? (
            <div className="mx-auto flex max-w-2xl flex-col gap-4 sm:gap-5 sm:pt-6">
              <span className="hidden sm:block">
                <Logo size={40} />
              </span>
              <p className="text-ink sm:text-lg">{mode === 'CV_BUILDER' ? t.cvBuilderLede : t.welcome}</p>
              {consent.known && !consent.on && (
                <p className="rounded-sm border border-line bg-raised px-3 py-2 text-sm text-ink-2">
                  {ai.copilotOff}{' '}
                  <Link
                    to="/settings?tab=privacy#ai"
                    className="font-medium text-ink underline underline-offset-2"
                  >
                    {ai.label}
                  </Link>
                </p>
              )}
              <ul className="flex flex-col gap-2" aria-label="Suggested prompts">
                {suggestions.map((s) => (
                  <li key={s}>
                    <button
                      type="button"
                      onClick={() => void submit(s)}
                      className="w-full rounded-md border border-line bg-surface px-4 py-2.5 text-left text-ink-2 hover:border-line-strong hover:text-ink sm:py-3"
                    >
                      {s}
                    </button>
                  </li>
                ))}
              </ul>
            </div>
          ) : (
            <ol className="mx-auto flex max-w-3xl flex-col gap-6">
              {turns.map((turn) => (
                <li key={turn.id} className={turn.role === 'user' ? 'self-end' : 'self-stretch'}>
                  {turn.role === 'user' ? (
                    <p className="max-w-prose rounded-lg rounded-br-xs bg-accent-soft px-4 py-2.5 whitespace-pre-wrap text-ink">
                      {turn.parts[0]?.type === 'text' ? turn.parts[0].text : ''}
                    </p>
                  ) : (
                    <AssistantTurn
                      turn={turn}
                      onRetry={
                        conversationId && !streaming && turn === turns.at(-1)
                          ? () => {
                              following.current = true;
                              void retry(conversationId, postingId ? { postingId } : undefined);
                            }
                          : undefined
                      }
                    />
                  )}
                </li>
              ))}
            </ol>
          )}
        </div>
        {/* A screen reader hears that an answer is on its way and when it is there, not every word of it. */}
        <p className="sr-only" role="status">
          {streaming ? t.thinking : turns.at(-1)?.role === 'assistant' ? t.answered : ''}
        </p>

        <form
          className="border-t border-line px-4 py-3 md:px-6"
          onSubmit={(e) => {
            e.preventDefault();
            void submit(draft);
          }}
        >
          <div className="mx-auto flex max-w-3xl items-end gap-2">
            <label htmlFor="copilot-input" className="sr-only">
              {t.inputLabel}
            </label>
            <textarea
              id="copilot-input"
              ref={input}
              rows={1}
              value={draft}
              onChange={(e) => {
                setDraft(e.target.value);
              }}
              onKeyDown={onKeyDown}
              placeholder={t.placeholder}
              className="max-h-40 min-h-11 min-w-0 flex-1 resize-none rounded-md border border-line-strong bg-surface px-3 py-2 leading-6 text-ink placeholder:text-ink-3 focus-visible:border-accent [field-sizing:content]"
            />
            {/* The buttons are icon only on a phone, so the message box gets the width. */}
            {streaming ? (
              <Button variant="secondary" icon="stop" onClick={stop} className="pointer-coarse:px-3">
                <span className="sr-only sm:not-sr-only">{t.stop}</span>
              </Button>
            ) : (
              <Button
                type="submit"
                variant="primary"
                icon="send"
                disabled={!draft.trim()}
                className="pointer-coarse:px-3"
              >
                <span className="sr-only sm:not-sr-only">{t.send}</span>
              </Button>
            )}
          </div>
        </form>
      </section>
    </div>
  );
}

function AssistantTurn({ turn, onRetry }: { turn: ChatTurn; onRetry?: (() => void) | undefined }) {
  const toast = useToast();
  const lastIndex = turn.parts.length - 1;
  const text = turn.parts
    .map((p) => (p.type === 'text' ? p.text : ''))
    .filter(Boolean)
    .join('\n\n');
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(text);
      toast.show(t.copied, 'success', { durationMs: 2500 });
    } catch {
      toast.show(t.copyFailed, 'error');
    }
  };
  return (
    <div className="flex flex-col gap-3">
      {turn.parts.length === 0 && turn.status === 'streaming' && (
        <p className="text-sm text-ink-3" role="status">
          {t.thinking}
        </p>
      )}
      {turn.parts.map((part, i) =>
        part.type === 'tool' ? (
          <ToolCard key={part.call.id} part={part} />
        ) : (
          <div key={i} className={cn(turn.status === 'streaming' && i === lastIndex && 'stream-caret')}>
            <Markdown text={part.text} />
          </div>
        ),
      )}
      {turn.status === 'stopped' && <p className="text-sm text-ink-3">{t.stopped}</p>}
      {turn.note && <p className="text-sm text-ink-3">{turn.note}</p>}
      {turn.status === 'error' && (
        <p role="alert" className="text-sm text-danger">
          {turn.error ?? fmt(t.error, { detail: '' })}
        </p>
      )}
      {turn.status !== 'streaming' && (text || (turn.status !== 'done' && onRetry)) && (
        <div className="-ml-2 flex gap-1">
          {text && (
            <button type="button" onClick={() => void copy()} className={turnAction}>
              <Icon name="copy" size={14} />
              {t.copy}
            </button>
          )}
          {turn.status !== 'done' && onRetry && (
            <button type="button" onClick={onRetry} className={turnAction}>
              <Icon name="retry" size={14} />
              {en.app.retry}
            </button>
          )}
        </div>
      )}
    </div>
  );
}
