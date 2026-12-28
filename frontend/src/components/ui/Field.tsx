import {
  cloneElement,
  forwardRef,
  isValidElement,
  useId,
  useState,
  type InputHTMLAttributes,
  type ReactElement,
  type ReactNode,
  type SelectHTMLAttributes,
  type TextareaHTMLAttributes,
} from 'react';
import { en } from '@/i18n/en';
import { cn } from '@/lib/cn';

const control =
  'w-full rounded-sm border border-line-strong bg-surface px-3 text-ink placeholder:text-ink-3 transition-colors duration-[var(--duration-fast)] hover:border-ink-3 focus-visible:border-accent aria-[invalid=true]:border-danger disabled:opacity-60';

export const Input = forwardRef<HTMLInputElement, InputHTMLAttributes<HTMLInputElement>>(function Input(
  { className, ...rest },
  ref,
) {
  return <input ref={ref} className={cn(control, 'h-10', className)} {...rest} />;
});

/** A password box with a Show/Hide button, so people can check what they typed (Nielsen #5). */
export const PasswordInput = forwardRef<
  HTMLInputElement,
  Omit<InputHTMLAttributes<HTMLInputElement>, 'type'>
>(function PasswordInput({ className, ...rest }, ref) {
  const [shown, setShown] = useState(false);
  return (
    <div className="relative">
      <input
        ref={ref}
        type={shown ? 'text' : 'password'}
        className={cn(control, 'h-10 pr-16', className)}
        {...rest}
      />
      <button
        type="button"
        aria-label={shown ? en.app.hidePassword : en.app.showPassword}
        aria-controls={rest.id}
        onClick={() => {
          setShown((v) => !v);
        }}
        className="absolute inset-y-1 right-1 rounded-xs px-2 text-sm font-medium text-ink-2 hover:bg-raised hover:text-ink"
      >
        {shown ? en.app.hide : en.app.show}
      </button>
    </div>
  );
});

export const Textarea = forwardRef<HTMLTextAreaElement, TextareaHTMLAttributes<HTMLTextAreaElement>>(
  function Textarea({ className, rows, style, ...rest }, ref) {
    // Grows with what is typed, so nothing is written or read through a slot; `rows` is where it starts.
    return (
      <textarea
        ref={ref}
        rows={rows}
        className={cn(control, 'field-sizing-content max-h-[65svh] min-h-20 py-2 leading-6', className)}
        style={{ minHeight: rows && rows > 2 ? `${rows * 1.5 + 1.125}rem` : undefined, ...style }}
        {...rest}
      />
    );
  },
);

export const Select = forwardRef<HTMLSelectElement, SelectHTMLAttributes<HTMLSelectElement>>(function Select(
  { className, children, ...rest },
  ref,
) {
  return (
    <select ref={ref} className={cn(control, 'select h-10 pr-9', className)} {...rest}>
      {children}
    </select>
  );
});

interface FieldProps {
  label: ReactNode;
  hint?: ReactNode;
  error?: string | null | undefined;
  className?: string;
  children: ReactElement<{ id?: string; 'aria-describedby'?: string; 'aria-invalid'?: boolean }>;
}

/** A visible label, an optional hint and an error, wired to the control with ids. */
export function Field({ label, hint, error, className, children }: FieldProps) {
  const id = useId();
  const hintId = `${id}-hint`;
  const errorId = `${id}-error`;
  const describedBy = [hint ? hintId : null, error ? errorId : null].filter(Boolean).join(' ') || undefined;
  const child = isValidElement(children)
    ? cloneElement(children, {
        id: children.props.id ?? id,
        'aria-describedby': describedBy,
        'aria-invalid': error ? true : undefined,
      })
    : children;
  return (
    <div className={cn('flex flex-col gap-1.5', className)}>
      <label htmlFor={children.props.id ?? id} className="text-sm font-medium text-ink">
        {label}
      </label>
      {child}
      {hint && !error && (
        <p id={hintId} className="text-sm text-ink-3">
          {hint}
        </p>
      )}
      {error && (
        <p id={errorId} className="text-sm text-danger">
          {error}
        </p>
      )}
    </div>
  );
}

interface CheckboxProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'type'> {
  label: ReactNode;
  description?: ReactNode;
}

export function Checkbox({ label, description, className, ...rest }: CheckboxProps) {
  const id = useId();
  return (
    <div className={cn('flex items-start gap-2.5', className)}>
      <input
        id={rest.id ?? id}
        type="checkbox"
        className="mt-0.5 size-4 shrink-0 accent-[var(--accent)]"
        {...rest}
      />
      <label htmlFor={rest.id ?? id} className="text-sm text-ink">
        {label}
        {description && <span className="block text-ink-3">{description}</span>}
      </label>
    </div>
  );
}

interface ToggleGroupProps<T extends string> {
  label: string;
  options: readonly T[];
  value: readonly T[];
  onChange: (value: T[]) => void;
  labelOf: (option: T) => string;
}

/** Multi-select as a row of toggle buttons (aria-pressed). Used for levels, arrangements, job types. */
export function ToggleGroup<T extends string>({
  label,
  options,
  value,
  onChange,
  labelOf,
}: ToggleGroupProps<T>) {
  return (
    <fieldset className="flex flex-col gap-1.5">
      <legend className="mb-1.5 text-sm font-medium text-ink">{label}</legend>
      <div className="flex flex-wrap gap-2">
        {options.map((o) => {
          const on = value.includes(o);
          return (
            <button
              key={o}
              type="button"
              aria-pressed={on}
              onClick={() => {
                onChange(on ? value.filter((v) => v !== o) : [...value, o]);
              }}
              className={cn(
                'h-9 rounded-sm border px-3 text-sm pointer-coarse:h-11 transition-colors duration-[var(--duration-fast)]',
                on
                  ? 'border-accent bg-accent-soft text-ink'
                  : 'border-line-strong text-ink-2 hover:border-ink-3 hover:text-ink',
              )}
            >
              {labelOf(o)}
            </button>
          );
        })}
      </div>
    </fieldset>
  );
}

interface ChoiceGroupProps<T extends string | number> {
  label: string;
  options: readonly T[];
  value: T;
  onChange: (value: T) => void;
  labelOf: (value: T) => string;
}

/** One choice out of a few, as buttons: easier on a phone than a number field or a select. */
export function ChoiceGroup<T extends string | number>({
  label,
  options,
  value,
  onChange,
  labelOf,
}: ChoiceGroupProps<T>) {
  return (
    <fieldset className="flex flex-col gap-1.5">
      <legend className="mb-1.5 text-sm font-medium text-ink">{label}</legend>
      <div role="radiogroup" aria-label={label} className="flex flex-wrap gap-2">
        {options.map((o) => {
          const on = o === value;
          return (
            <button
              key={o}
              type="button"
              role="radio"
              aria-checked={on}
              onClick={() => {
                onChange(o);
              }}
              className={cn(
                'h-9 rounded-sm border px-3 text-sm pointer-coarse:h-11 transition-colors duration-[var(--duration-fast)]',
                on
                  ? 'border-accent bg-accent-soft text-ink'
                  : 'border-line-strong text-ink-2 hover:border-ink-3 hover:text-ink',
              )}
            >
              {labelOf(o)}
            </button>
          );
        })}
      </div>
    </fieldset>
  );
}

interface SwitchProps {
  checked: boolean;
  onChange: (checked: boolean) => void;
  label: string;
  disabled?: boolean;
}

export function Switch({ checked, onChange, label, disabled }: SwitchProps) {
  return (
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label={label}
      disabled={disabled}
      onClick={() => {
        onChange(!checked);
      }}
      className={cn(
        // The 40x24 track sits in a 44px-tall hit area on touch screens (Fitts).
        'switch relative h-6 w-10 shrink-0 rounded-full border transition-colors duration-[var(--duration-fast)] before:absolute before:-inset-y-2.5 before:inset-x-0 disabled:opacity-50',
        checked ? 'border-accent bg-accent' : 'border-line-strong bg-raised',
      )}
    >
      {/* Toggle squash: the thumb stretches while pressed (see .switch-thumb). */}
      <span aria-hidden className="switch-thumb absolute top-0.5 left-0 h-4 rounded-full bg-surface shadow" />
    </button>
  );
}
