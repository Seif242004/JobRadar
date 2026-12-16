import { isRouteErrorResponse, useRouteError } from 'react-router';
import { ButtonLink } from '@/components/ui/Button';
import { en } from '@/i18n/en';
import { messageOf } from '@/lib/http/errors';

/** Route-level error boundary: what failed, and a way back. */
export function RouteError() {
  const error = useRouteError();
  if (isRouteErrorResponse(error) && error.status === 404) return <NotFound />;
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
    <div className="flex max-w-lg flex-col items-start gap-4 p-8">
      <h1 className="text-2xl font-semibold">{en.errors.notFoundTitle}</h1>
      <p className="text-ink-2">{en.errors.notFoundBody}</p>
      <ButtonLink to="/" variant="primary">
        {en.errors.goHome}
      </ButtonLink>
    </div>
  );
}
