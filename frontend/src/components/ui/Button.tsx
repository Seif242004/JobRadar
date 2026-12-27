import { forwardRef, type AnchorHTMLAttributes, type ButtonHTMLAttributes, type ReactNode } from 'react';
import { Link, type LinkProps } from 'react-router';
import { cn } from '@/lib/cn';
import { Icon, type IconName } from './Icon';
import { Spinner } from './Spinner';

type Variant = 'primary' | 'secondary' | 'ghost' | 'danger';
type Size = 'sm' | 'md';

const base =
  'inline-flex items-center justify-center gap-2 font-medium whitespace-nowrap rounded-sm transition-colors duration-[var(--duration-fast)] disabled:opacity-50 disabled:cursor-not-allowed select-none';
const variants: Record<Variant, string> = {
  primary: 'bg-accent text-accent-ink hover:bg-accent-strong',
  secondary: 'bg-surface text-ink border border-line-strong hover:bg-raised',
  ghost: 'text-ink-2 hover:text-ink hover:bg-raised',
  danger: 'bg-danger text-canvas hover:opacity-90',
};
// On touch screens every button is at least 44px tall (Fitts's law); mouse users keep the denser size.
const sizes: Record<Size, string> = {
  sm: 'h-8 px-3 text-sm pointer-coarse:h-11',
  md: 'h-10 px-4 text-base pointer-coarse:h-11',
};

function buttonClass(variant: Variant = 'secondary', size: Size = 'md', className?: string) {
  return cn(base, variants[variant], sizes[size], className);
}

interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: Variant;
  size?: Size;
  icon?: IconName;
  loading?: boolean;
  /** Button to progress: 0 to 1 fills the button from the left while the work runs. */
  progress?: number | undefined;
  children?: ReactNode;
}

export const Button = forwardRef<HTMLButtonElement, ButtonProps>(function Button(
  {
    variant = 'secondary',
    size = 'md',
    icon,
    loading = false,
    progress,
    className,
    children,
    disabled,
    type,
    ...rest
  },
  ref,
) {
  const filling = progress !== undefined;
  return (
    <button
      ref={ref}
      type={type ?? 'button'}
      className={buttonClass(variant, size, cn(filling && 'relative overflow-hidden', className))}
      disabled={disabled ?? loading}
      aria-busy={loading || undefined}
      {...rest}
    >
      {filling && (
        <span aria-hidden className="btn-progress" style={{ ['--p' as string]: String(progress) }} />
      )}
      {loading ? (
        <Spinner size={size === 'sm' ? 14 : 16} />
      ) : icon ? (
        <Icon name={icon} size={16} className="shrink-0" />
      ) : null}
      {filling ? <span className="relative">{children}</span> : children}
    </button>
  );
});

interface IconButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  icon: IconName;
  label: string;
  variant?: Variant;
  size?: Size;
}

/** Square icon-only button. The label is both the accessible name and the hover tooltip. */
export const IconButton = forwardRef<HTMLButtonElement, IconButtonProps>(function IconButton(
  { icon, label, variant = 'ghost', size = 'md', className, type, ...rest },
  ref,
) {
  return (
    <button
      ref={ref}
      type={type ?? 'button'}
      aria-label={label}
      title={label}
      className={cn(
        base,
        variants[variant],
        size === 'sm' ? 'size-8 pointer-coarse:size-11' : 'size-10 pointer-coarse:size-11',
        className,
      )}
      {...rest}
    >
      <Icon name={icon} size={size === 'sm' ? 16 : 18} />
    </button>
  );
});

interface ButtonLinkProps extends LinkProps {
  variant?: Variant;
  size?: Size;
  icon?: IconName;
}

export function ButtonLink({
  variant = 'secondary',
  size = 'md',
  icon,
  className,
  children,
  ...rest
}: ButtonLinkProps) {
  return (
    <Link
      className={buttonClass(variant, size, typeof className === 'string' ? className : undefined)}
      {...rest}
    >
      {icon && <Icon name={icon} size={16} />}
      {children}
    </Link>
  );
}

/** A plain link that looks like a button, for pages outside this app's router such as the demo site. */
export function AnchorButton({
  variant = 'secondary',
  size = 'md',
  icon,
  className,
  children,
  ...rest
}: ExternalButtonLinkProps) {
  return (
    <a className={buttonClass(variant, size, className)} {...rest}>
      {icon && <Icon name={icon} size={16} />}
      {children}
    </a>
  );
}

interface ExternalButtonLinkProps extends AnchorHTMLAttributes<HTMLAnchorElement> {
  href: string;
  variant?: Variant;
  size?: Size;
  icon?: IconName;
}

/** A link to another site that looks like a button. It always opens in a new tab, without an opener. */
export function ExternalButtonLink({
  variant = 'secondary',
  size = 'md',
  icon,
  className,
  children,
  ...rest
}: ExternalButtonLinkProps) {
  return (
    <a target="_blank" rel="noopener noreferrer" className={buttonClass(variant, size, className)} {...rest}>
      {icon && <Icon name={icon} size={16} />}
      {children}
    </a>
  );
}

/** A mailto: link that looks like a button. It stays in this tab, so the person's mail app opens. */
export function MailButtonLink({
  variant = 'secondary',
  size = 'md',
  icon,
  className,
  children,
  ...rest
}: ExternalButtonLinkProps) {
  return (
    <a className={buttonClass(variant, size, className)} {...rest}>
      {icon && <Icon name={icon} size={16} />}
      {children}
    </a>
  );
}
