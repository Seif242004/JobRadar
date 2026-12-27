import { useState, type ChangeEvent, type SyntheticEvent, type ReactNode } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router';
import { identityApi } from '@/api/identity';
import { Logo } from '@/components/domain/Logo';
import { AnchorButton, Button } from '@/components/ui/Button';
import { Field, Input, PasswordInput } from '@/components/ui/Field';
import { en } from '@/i18n/en';
import { ApiError, messageOf } from '@/lib/http/errors';
import { DEMO_ACCOUNT, DEMO_URL } from './demo';

const t = en.auth;
const MOCK = import.meta.env.VITE_API_MOCK === 'true';
const DEMO = DEMO_ACCOUNT;

/** A phone must not capitalise or correct an address or a code. */
const EMAIL_KEYS = { autoCapitalize: 'none', autoCorrect: 'off', spellCheck: false } as const;

type Errors = Partial<Record<'email' | 'password' | 'displayName' | 'inviteCode', string>>;

function validate(values: Record<string, string>, fields: (keyof Errors)[]): Errors {
  const errors: Errors = {};
  for (const f of fields) {
    const v = values[f]?.trim() ?? '';
    if (!v) errors[f] = t.required;
    else if (f === 'email' && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(v)) errors[f] = t.invalidEmail;
    else if (f === 'password' && v.length < 10) errors[f] = t.shortPassword;
  }
  return errors;
}

/** Puts the cursor in the first field that needs another look, with what is wrong read out with it. */
function focusFirstWrong(form: HTMLFormElement) {
  // After the errors have rendered, so the field already points at its message.
  requestAnimationFrame(() => {
    form.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus();
  });
}

/** Only allow same-app redirects after sign-in. */
function safeNext(next: string | null): string {
  return next?.startsWith('/') && !next.startsWith('//') ? next : '/';
}

function AuthFrame({
  title,
  lede,
  children,
  footer,
}: {
  title: string;
  lede: string;
  children: ReactNode;
  footer: ReactNode;
}) {
  return (
    <main className="grid min-h-dvh place-items-center px-4 pt-[max(2.5rem,env(safe-area-inset-top))] pb-10">
      <div className="flex w-full max-w-sm flex-col gap-6">
        <div className="flex items-center gap-2.5">
          <Logo size={32} />
          <span className="font-display text-xl font-semibold">{en.app.name}</span>
        </div>
        <div className="flex flex-col gap-1.5">
          <h1 className="text-2xl font-semibold">{title}</h1>
          <p className="text-ink-2">{lede}</p>
        </div>
        {children}
        <p className="text-sm text-ink-2">{footer}</p>
        {MOCK && (
          <p className="rounded-sm border border-line bg-surface p-3 text-sm text-ink-3">{t.demoHint}</p>
        )}
      </div>
    </main>
  );
}

export function SignInPage() {
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const [values, setValues] = useState({ email: '', password: '' });
  const [errors, setErrors] = useState<Errors>({});
  const [formError, setFormError] = useState<string | null>(params.get('expired') ? t.sessionEnded : null);
  const [busy, setBusy] = useState(false);

  const onBlur = (field: keyof Errors) => {
    setErrors((e) => ({ ...e, [field]: validate(values, [field])[field] }));
  };
  const signIn = async (email: string, password: string) => {
    setBusy(true);
    setFormError(null);
    try {
      await identityApi.login(email, password);
      void navigate(safeNext(params.get('next')), { replace: true });
    } catch (err) {
      setFormError(err instanceof ApiError && err.status === 401 ? t.badCredentials : messageOf(err));
    } finally {
      setBusy(false);
    }
  };
  const onSubmit = async (e: SyntheticEvent<HTMLFormElement>) => {
    e.preventDefault();
    const found = validate(values, ['email', 'password']);
    setErrors(found);
    if (Object.values(found).some(Boolean)) {
      focusFirstWrong(e.currentTarget);
      return;
    }
    await signIn(values.email.trim(), values.password);
  };

  return (
    <AuthFrame
      title={t.signInTitle}
      lede={t.signInLede}
      footer={
        <>
          {t.needAccount}{' '}
          <Link className="font-medium text-accent-strong underline underline-offset-2" to="/join">
            {t.toCreate}
          </Link>
        </>
      }
    >
      <form noValidate onSubmit={(e) => void onSubmit(e)} className="flex flex-col gap-4">
        <Field label={t.email} error={errors.email}>
          <Input
            type="email"
            autoComplete="username"
            {...EMAIL_KEYS}
            enterKeyHint="next"
            value={values.email}
            onBlur={() => {
              onBlur('email');
            }}
            onChange={(e) => {
              setValues((v) => ({ ...v, email: e.target.value }));
              setErrors((er) => ({ ...er, email: undefined }));
            }}
          />
        </Field>
        <Field label={t.password} error={errors.password}>
          <PasswordInput
            autoComplete="current-password"
            enterKeyHint="go"
            value={values.password}
            onBlur={() => {
              onBlur('password');
            }}
            onChange={(e) => {
              setValues((v) => ({ ...v, password: e.target.value }));
              setErrors((er) => ({ ...er, password: undefined }));
            }}
          />
        </Field>
        {formError && (
          <p role="alert" className="text-sm text-danger">
            {formError}
          </p>
        )}
        <Button type="submit" variant="primary" loading={busy}>
          {busy ? t.signingIn : t.signIn}
        </Button>
        {MOCK && (
          // The demo should be one tap away for anyone opening the link from a CV.
          <Button
            type="button"
            variant="secondary"
            disabled={busy}
            onClick={() => void signIn(DEMO.email, DEMO.password)}
          >
            {t.tryDemo}
          </Button>
        )}
        {DEMO_URL && (
          <AnchorButton href={DEMO_URL} variant="secondary">
            {t.tryDemo}
          </AnchorButton>
        )}
      </form>
    </AuthFrame>
  );
}

export function CreateAccountPage() {
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const [values, setValues] = useState({
    inviteCode: params.get('invite') ?? '',
    displayName: '',
    email: '',
    password: '',
  });
  const [errors, setErrors] = useState<Errors>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  // The server decides whether a code is needed; the live site is invite-only, the demo is not.
  const fields: (keyof Errors)[] = ['displayName', 'email', 'password'];

  const onSubmit = async (e: SyntheticEvent<HTMLFormElement>) => {
    e.preventDefault();
    const found = validate(values, fields);
    setErrors(found);
    if (Object.values(found).some(Boolean)) {
      focusFirstWrong(e.currentTarget);
      return;
    }
    setBusy(true);
    setFormError(null);
    try {
      await identityApi.register({
        inviteCode: values.inviteCode.trim() || undefined,
        displayName: values.displayName.trim(),
        email: values.email.trim(),
        password: values.password,
      });
      void navigate('/welcome', { replace: true });
    } catch (err) {
      setFormError(messageOf(err));
    } finally {
      setBusy(false);
    }
  };

  const handlers = (field: keyof Errors) => ({
    onBlur: () => {
      setErrors((er) => ({ ...er, [field]: validate(values, [field])[field] }));
    },
    onChange: (e: ChangeEvent<HTMLInputElement>) => {
      setValues((v) => ({ ...v, [field]: e.target.value }));
      setErrors((er) => ({ ...er, [field]: undefined }));
    },
  });
  const input = (
    field: keyof Errors,
    props: { type?: string; autoComplete?: string; hint?: string; label: string },
  ) => (
    <Field label={props.label} hint={props.hint} error={errors[field]}>
      {props.type === 'password' ? (
        <PasswordInput
          enterKeyHint="go"
          autoComplete={props.autoComplete}
          value={values[field]}
          {...handlers(field)}
        />
      ) : (
        <Input
          type={props.type ?? 'text'}
          {...(props.type === 'email' || field === 'inviteCode' ? EMAIL_KEYS : {})}
          enterKeyHint="next"
          autoComplete={props.autoComplete}
          value={values[field]}
          {...handlers(field)}
        />
      )}
    </Field>
  );

  return (
    <AuthFrame
      title={t.createTitle}
      lede={t.createLede}
      footer={
        <>
          {t.haveAccount}{' '}
          <Link className="font-medium text-accent-strong underline underline-offset-2" to="/sign-in">
            {t.toSignIn}
          </Link>
        </>
      }
    >
      <form noValidate onSubmit={(e) => void onSubmit(e)} className="flex flex-col gap-4">
        {input('inviteCode', {
          label: MOCK ? t.inviteCodeOptional : t.inviteCode,
          autoComplete: 'off',
          hint: MOCK ? undefined : t.inviteHint,
        })}
        {DEMO_URL && (
          <p className="text-sm text-ink-2">
            {t.noInvite}{' '}
            <a href={DEMO_URL} className="font-medium text-accent-strong underline underline-offset-2">
              {t.tryDemoLink}
            </a>
          </p>
        )}
        {input('displayName', { label: t.displayName, autoComplete: 'name' })}
        {input('email', { label: t.email, type: 'email', autoComplete: 'email' })}
        {input('password', {
          label: t.password,
          type: 'password',
          autoComplete: 'new-password',
          hint: t.passwordHint,
        })}
        {formError && (
          <p role="alert" className="text-sm text-danger">
            {formError}
          </p>
        )}
        <Button type="submit" variant="primary" loading={busy}>
          {busy ? t.creating : t.createAccount}
        </Button>
      </form>
    </AuthFrame>
  );
}
