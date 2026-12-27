import { useEffect, useId, useRef, useState } from 'react';
import { Link } from 'react-router';
import { SwapIcon } from '@/components/ui/Craft';
import { Icon, type IconName } from '@/components/ui/Icon';
import { en } from '@/i18n/en';
import { setThemeChoice } from '@/lib/theme';
import { useThemeName } from './useThemeName';

/**
 * The one place for "who am I and how do I leave": the signed-in email, Help, theme, Settings and
 * Sign out (Exit demo in the demo). A disclosure, not an ARIA menu: Tab moves through the items,
 * Escape or a click outside closes it and focus goes back to the button.
 */
export function AccountMenu({
  name,
  email,
  admin,
  demo,
  onSignOut,
}: {
  name: string | null | undefined;
  email: string | undefined;
  admin: boolean;
  demo: boolean;
  onSignOut: () => void;
}) {
  const [open, setOpen] = useState(false);
  const button = useRef<HTMLButtonElement>(null);
  const panel = useRef<HTMLDivElement>(null);
  const id = useId();
  const t = en.account;

  useEffect(() => {
    if (!open) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setOpen(false);
        button.current?.focus();
      }
    };
    const onDown = (e: PointerEvent) => {
      const target = e.target as Node;
      if (!panel.current?.contains(target) && !button.current?.contains(target)) setOpen(false);
    };
    document.addEventListener('keydown', onKey);
    document.addEventListener('pointerdown', onDown);
    return () => {
      document.removeEventListener('keydown', onKey);
      document.removeEventListener('pointerdown', onDown);
    };
  }, [open]);

  const close = () => setOpen(false);
  const toggleTheme = () => {
    setThemeChoice(document.documentElement.dataset.theme === 'light' ? 'dark' : 'light');
  };
  const theme = useThemeName();
  const shown = name?.trim() ? name.trim() : email;
  const initial = (shown?.[0] ?? '?').toUpperCase();

  return (
    <div className="relative">
      <button
        ref={button}
        type="button"
        aria-expanded={open}
        aria-controls={id}
        aria-label={t.open}
        title={t.open}
        data-tour="account"
        onClick={() => setOpen((o) => !o)}
        className="inline-flex size-10 items-center justify-center rounded-full hover:bg-raised"
      >
        <span
          aria-hidden
          className="inline-flex size-8 items-center justify-center rounded-full border border-line-strong bg-raised text-sm font-semibold text-ink"
        >
          <span className="glyph-center">{initial}</span>
        </span>
      </button>
      {open && (
        <div
          ref={panel}
          id={id}
          className="pop-origin absolute top-12 right-0 z-40 w-72 max-w-[calc(100vw-2rem)] rounded-md border border-line-strong bg-surface p-1.5 shadow-[var(--shadow-overlay)]"
        >
          <div className="px-3 pt-2 pb-3">
            <p className="text-xs text-ink-3">{demo ? t.demoLabel : t.signedInAs}</p>
            <p className="truncate font-medium text-ink">{shown ?? '…'}</p>
            {shown !== email && <p className="truncate text-sm text-ink-3">{email}</p>}
          </div>
          <div className="border-t border-line py-1">
            <Item to="/settings" icon="gear" label={en.nav.settings} onClick={close} />
            {admin && <Item to="/admin" icon="shield" label={en.nav.admin} onClick={close} />}
            <Item to="/help" icon="help" label={en.nav.help} onClick={close} />
            <button
              type="button"
              onClick={toggleTheme}
              className="flex h-10 w-full items-center gap-3 rounded-sm px-3 text-left text-ink-2 hover:bg-raised hover:text-ink"
            >
              {/* Crossfade with blur: the sun and moon trade places when the theme flips. */}
              <SwapIcon on={theme === 'light'} off="sun" onIcon="moon" size={18} />
              <span className="[[data-theme=light]_&]:hidden">{en.nav.themeToLight}</span>
              <span className="[[data-theme=dark]_&]:hidden">{en.nav.themeToDark}</span>
            </button>
          </div>
          <div className="border-t border-line pt-1">
            <button
              type="button"
              onClick={() => {
                close();
                onSignOut();
              }}
              className="flex h-10 w-full items-center gap-3 rounded-sm px-3 text-left text-ink hover:bg-raised"
            >
              <Icon name="logout" />
              {demo ? t.exitDemo : t.signOut}
            </button>
            {!demo && <p className="px-3 pt-1 pb-2 text-xs text-ink-3">{t.switchHint}</p>}
          </div>
        </div>
      )}
    </div>
  );
}

function Item({
  to,
  icon,
  label,
  onClick,
}: {
  to: string;
  icon: IconName;
  label: string;
  onClick: () => void;
}) {
  return (
    <Link
      to={to}
      onClick={onClick}
      className="flex h-10 items-center gap-3 rounded-sm px-3 text-ink-2 hover:bg-raised hover:text-ink"
    >
      <Icon name={icon} />
      {label}
    </Link>
  );
}
