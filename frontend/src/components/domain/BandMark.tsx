import type { MatchBand } from '@/api/common';
import { en } from '@/i18n/en';
import { cn } from '@/lib/cn';
import { bandColor, bandTextClass } from './bands';

/** A coloured dot and the band name. Colour is never the only carrier: the word is always there. */
export function BandMark({ band, className }: { band: MatchBand; className?: string }) {
  return (
    <span
      className={cn('inline-flex items-center gap-1.5 text-sm font-medium', bandTextClass[band], className)}
    >
      <span aria-hidden className="size-2 rounded-full" style={{ background: bandColor[band] }} />
      {en.bands[band]}
    </span>
  );
}
