import type { FitLevel } from '@/api/common';
import { en } from '@/i18n/en';
import { cn } from '@/lib/cn';
import { fitColor } from './bands';

const fitText: Record<FitLevel, string> = {
  TOP: 'text-hot',
  GOOD: 'text-warm',
  POSSIBLE: 'text-backlog',
};

/** "Top match", "Good match" or "Possible match" with its coloured dot. */
export function FitMark({ level, className }: { level: FitLevel; className?: string }) {
  return (
    <span className={cn('inline-flex items-center gap-1.5 text-sm font-medium', fitText[level], className)}>
      <span aria-hidden className="size-2 rounded-full" style={{ background: fitColor[level] }} />
      {en.fitLevels[level]}
    </span>
  );
}
