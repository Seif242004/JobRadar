import { useEffect, useState } from 'react';
import { isRouteErrorResponse, useRouteError } from 'react-router';
import { Button, ButtonLink } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { Page } from '@/components/ui/Page';
import { en } from '@/i18n/en';
import { messageOf } from '@/lib/http/errors';
import { useOnline } from '@/lib/useOnline';

/** Route-level error boundary: what failed, and a way back. */
export function RouteError() {
  const error = useRouteError();
  const online = useOnline();
  const [wasOffline] = useState(!online);
  // Nothing to press after a tunnel or a lift: the page loads itself once the connection is back.
  useEffect(() => {
    if (wasOffline && online) window.location.reload();
  }, [wasOffline, online]);
  if (isRouteErrorResponse(error) && error.status === 404) return <NotFound />;
  if (wasOffline)
    return (
      <main className="mx-auto flex max-w-lg flex-col items-start gap-4 p-8">
        <Icon name="wifiOff" size={28} className="text-warm" />
        <h1 className="text-2xl font-semibold">{en.errors.offlineTitle}</h1>
        <p className="text-ink-2">{en.errors.offlineBody}</p>
        <Button
          variant="primary"
          onClick={() => {
            window.location.reload();
          }}
        >
          {en.app.retry}
        </Button>
      </main>
    );
  return (
    <main className="mx-auto flex max-w-lg flex-col items-start gap-4 p-8">
      <h1 className="text-2xl font-semibold">{en.errors.pageTitle}</h1>
      <p className="text-ink-2">{en.errors.pageBody}</p>
      <p className="text-sm text-ink-3">{messageOf(error)}</p>
      <div className="flex gap-2">
        <button
          type="button"
          className="h-10 rounded-sm bg-accent px-4 font-medium text-accent-ink"
          onClick={() => {
            window.location.reload();
          }}
        >
          {en.app.retry}
        </button>
        <a
          className="inline-flex h-10 items-center rounded-sm border border-line-strong px-4"
          href={import.meta.env.BASE_URL}
        >
          {en.errors.goHome}
        </a>
      </div>
    </main>
  );
}

export function NotFound() {
  return (
    <Page title={en.errors.notFoundTitle} lede={en.errors.notFoundBody}>
      <ButtonLink to="/" variant="primary" className="self-start">
        {en.errors.goHome}
      </ButtonLink>
    </Page>
  );
}
