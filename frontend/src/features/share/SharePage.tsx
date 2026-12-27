import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useEffect, useMemo, useRef, useState, type SyntheticEvent } from 'react';
import { useNavigate, useSearchParams } from 'react-router';
import { ingestionApi, type ManualPostingInput } from '@/api/ingestion';
import { qk } from '@/api/queryKeys';
import { Button } from '@/components/ui/Button';
import { Field, Input, Textarea } from '@/components/ui/Field';
import { Page, Panel } from '@/components/ui/Page';
import { useToast } from '@/components/ui/toastContext';
import { share as shareText } from '@/i18n/share';
import { fmt } from '@/i18n/fmt';
import { ApiError, messageOf } from '@/lib/http/errors';
import { bookmarkletHref, isWebLink, readShared, unreadableSite, withScheme } from './sharedLink';

const t = shareText;

/** Problem codes that mean "the link is fine, but only pasted text will do". */
const NEEDS_TEXT = new Set(['host-not-fetched', 'robots-disallowed', 'posting-unreadable']);

/**
 * /share: the PWA share target (manifest share_target, GET ?title&text&url), the bookmarklet's
 * landing page and the "Add a job" button. A link goes to POST /postings/manual first; when the
 * site cannot be read, the same form asks for the pasted text and keeps the link as the apply link.
 */
export function SharePage() {
  const [params] = useSearchParams();
  const shared = useMemo(() => readShared(params), [params]);
  const blockedSite = shared.url ? unreadableSite(shared.url) : null;
  const [mode, setMode] = useState<'link' | 'text'>(blockedSite ? 'text' : 'link');
  const [url, setUrl] = useState(shared.url);
  const [text, setText] = useState('');
  const [title, setTitle] = useState(blockedSite ? shared.hint : '');
  const [company, setCompany] = useState('');
  const [notice, setNotice] = useState<string | null>(
    blockedSite ? fmt(t.unreadableHost, { site: blockedSite }) : null,
  );
  const [fieldError, setFieldError] = useState<string | null>(null);
  const navigate = useNavigate();
  const toast = useToast();
  const queryClient = useQueryClient();
  const textRef = useRef<HTMLTextAreaElement>(null);

  const add = useMutation({
    mutationFn: (input: ManualPostingInput) => ingestionApi.addManual(input),
    onSuccess: (posting) => {
      queryClient.setQueryData(qk.posting(posting.id), posting);
      void queryClient.invalidateQueries({ queryKey: qk.matches.all });
      toast.show(t.saved, 'success');
      void navigate(`/postings/${posting.id}`, { replace: true });
    },
    onError: (e) => {
      if (e instanceof ApiError && (NEEDS_TEXT.has(e.code ?? '') || e.status === 502)) {
        const site = unreadableSite(url);
        setNotice(site ? fmt(t.unreadableHost, { site }) : e.status === 502 ? t.unreachable : t.unreadable);
        setMode('text');
        return;
      }
      toast.show(messageOf(e), 'error');
    },
  });

  // Someone adding a job has nearly always just copied it. A page that was copied whole goes in as text.
  const canPaste = 'clipboard' in navigator && 'readText' in navigator.clipboard;
  const paste = async () => {
    setFieldError(null);
    let copied: string;
    try {
      copied = (await navigator.clipboard.readText()).trim();
    } catch {
      toast.show(t.pasteBlocked, 'error');
      return;
    }
    const link = /https?:\/\/\S+/.exec(copied)?.[0] ?? '';
    if (link && copied.length < 600) setUrl(link);
    else if (copied.length >= 200) {
      setText(copied);
      setMode('text');
    } else setFieldError(t.pasteEmpty);
  };

  // Moving to the text step puts the cursor where the paste goes.
  useEffect(() => {
    if (mode === 'text' && notice) textRef.current?.focus();
  }, [mode, notice]);

  const submit = (e: SyntheticEvent<HTMLFormElement>) => {
    e.preventDefault();
    setFieldError(null);
    const link = withScheme(url.trim());
    if (mode === 'link') {
      if (!isWebLink(link)) {
        setFieldError(link ? t.badLink : t.needSomething);
        return;
      }
      const site = unreadableSite(link);
      if (site) {
        setNotice(fmt(t.unreadableHost, { site }));
        setMode('text');
        return;
      }
      add.mutate({ url: link });
      return;
    }
    if (!text.trim()) {
      setFieldError(t.needSomething);
      return;
    }
    add.mutate({
      text: text.trim(),
      title: title.trim() || undefined,
      companyName: company.trim() || undefined,
      applyUrl: isWebLink(link) ? link : undefined,
    });
  };

  return (
    <Page title={t.title} lede={t.lede}>
      <Panel className="p-5 md:p-6">
        <form className="flex max-w-2xl flex-col gap-4" onSubmit={submit} noValidate>
          {notice && (
            <p role="status" className="rounded-md border border-warm/50 px-3 py-2 text-sm text-ink">
              {notice}
            </p>
          )}
          <Field
            label={t.link}
            hint={t.linkHint}
            error={mode === 'link' ? (fieldError ?? undefined) : undefined}
          >
            <PasteInput
              value={url}
              onPaste={canPaste && mode === 'link' && !url ? () => void paste() : undefined}
              onChange={(value) => {
                setUrl(value);
                setFieldError(null);
              }}
            />
          </Field>
          {mode === 'text' && (
            <>
              <Field label={t.text} hint={t.textHint} error={fieldError ?? undefined}>
                <Textarea
                  ref={textRef}
                  rows={10}
                  value={text}
                  onChange={(e) => {
                    setText(e.target.value);
                    setFieldError(null);
                  }}
                />
              </Field>
              <div className="grid gap-4 sm:grid-cols-2">
                <Field label={t.jobTitle}>
                  <Input value={title} onChange={(e) => setTitle(e.target.value)} />
                </Field>
                <Field label={t.company}>
                  <Input
                    value={company}
                    autoComplete="organization"
                    onChange={(e) => setCompany(e.target.value)}
                  />
                </Field>
              </div>
            </>
          )}
          <div className="flex flex-wrap items-center gap-3">
            <Button type="submit" variant="primary" icon="plus" loading={add.isPending}>
              {add.isPending ? t.saving : t.save}
            </Button>
            <Button
              type="button"
              variant="ghost"
              onClick={() => {
                setFieldError(null);
                setNotice(null);
                setMode(mode === 'link' ? 'text' : 'link');
              }}
            >
              {mode === 'link' ? t.textInstead : t.linkInstead}
            </Button>
          </div>
        </form>
      </Panel>
      <Bookmarklet />
    </Page>
  );
}

/** The link box with Paste inside it, where the thumb already is. */
function PasteInput({
  value,
  onChange,
  onPaste,
  ...rest
}: {
  value: string;
  onChange: (value: string) => void;
  onPaste: (() => void) | undefined;
  id?: string;
}) {
  return (
    <div className="relative">
      <Input
        type="text"
        inputMode="url"
        autoComplete="url"
        autoCapitalize="none"
        spellCheck={false}
        placeholder="https://"
        value={value}
        className={onPaste && 'pr-20'}
        onChange={(e) => {
          onChange(e.target.value);
        }}
        {...rest}
      />
      {onPaste && (
        <button
          type="button"
          onClick={onPaste}
          className="absolute inset-y-1 right-1 rounded-xs px-3 text-sm font-medium text-accent-strong hover:bg-raised"
        >
          {t.paste}
        </button>
      )}
    </div>
  );
}

/** Shown on wide screens only: a bookmarks bar is a desktop thing; phones use the share sheet. */
function Bookmarklet() {
  const ref = useRef<HTMLAnchorElement>(null);
  useEffect(() => {
    // React refuses javascript: URLs in props, so the address is set on the element directly.
    const share = new URL(`${import.meta.env.BASE_URL}share`, window.location.origin).href;
    ref.current?.setAttribute('href', bookmarkletHref(share));
  }, []);
  return (
    <Panel className="hidden p-5 md:block md:p-6">
      <h2 className="text-lg font-semibold">{t.bookmarkletTitle}</h2>
      <p className="mt-1 max-w-prose text-ink-2">{t.bookmarkletBody}</p>
      <a
        ref={ref}
        className="mt-4 inline-flex items-center gap-2 rounded-sm border border-accent px-3 py-1.5 text-sm font-medium text-accent-strong"
        onClick={(e) => {
          // Clicking it here would only reopen this page; it is meant to be dragged.
          e.preventDefault();
        }}
      >
        {t.bookmarklet}
      </a>
    </Panel>
  );
}
