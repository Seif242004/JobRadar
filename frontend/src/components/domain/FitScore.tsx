import { en } from '@/i18n/en';
import { fmt } from '@/i18n/fmt';
import { cn } from '@/lib/cn';

/**
 * The fit score as a number with a thin arc beneath, echoing the radar: the arc fills with fit.
 * Large on detail pages, compact in lists.
 */
export function FitScore({
  fit,
  size = 'sm',
  className,
}: {
  fit: number | null | undefined;
  size?: 'sm' | 'lg';
  className?: string;
}) {
  if (fit === null || fit === undefined) {
    return <span className={cn('text-sm text-ink-3', className)}>{en.matches.noFit}</span>;
  }
  const value = Math.round(fit);
  const dim = size === 'lg' ? 64 : 40;
  const stroke = size === 'lg' ? 4 : 3;
  const r = dim / 2 - stroke;
  const circumference = Math.PI * r; // half circle
  const tone = value >= 80 ? 'var(--accent-strong)' : value >= 60 ? 'var(--ink)' : 'var(--ink-3)';
  return (
    <span
      className={cn('relative inline-flex shrink-0 flex-col items-center', className)}
      style={{ width: dim }}
      aria-label={fmt(en.matches.fit, { n: value })}
      role="img"
    >
      <svg width={dim} height={dim / 2 + stroke} viewBox={`0 0 ${dim} ${dim / 2 + stroke}`} aria-hidden>
        <path
          d={`M ${stroke} ${dim / 2} A ${r} ${r} 0 0 1 ${dim - stroke} ${dim / 2}`}
          fill="none"
          stroke="var(--line)"
          strokeWidth={stroke}
          strokeLinecap="round"
        />
        <path
          d={`M ${stroke} ${dim / 2} A ${r} ${r} 0 0 1 ${dim - stroke} ${dim / 2}`}
          fill="none"
          stroke={tone}
          strokeWidth={stroke}
          strokeLinecap="round"
          strokeDasharray={`${(circumference * value) / 100} ${circumference}`}
        />
      </svg>
      <span
        className={cn(
          'tabular font-display leading-none font-semibold',
          size === 'lg' ? '-mt-5 text-2xl' : '-mt-3.5 text-base',
        )}
        style={{ color: tone }}
      >
        {value}
      </span>
    </span>
  );
}
