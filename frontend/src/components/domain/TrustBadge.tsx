import { en } from '@/i18n/en';
import type { Trust } from '@/api/common';
import { Icon } from '@/components/ui/Icon';

/** Shown only when a posting carries trust flags; the detail page explains each one. */
export function TrustBadge({ trust }: { trust: Trust }) {
  if (trust.flags.length === 0) return null;
  return (
    <span
      className="inline-flex items-center gap-1 text-sm font-medium text-warm"
      title={trust.flags.join(', ')}
    >
      <Icon name="flag" size={14} />
      {en.matches.trustFlagged}
    </span>
  );
}
