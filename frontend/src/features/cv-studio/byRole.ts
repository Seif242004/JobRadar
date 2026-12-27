import type { Bullet } from '@/api/profile';

/** Bullets under the role or project they belong to, in the order each one first appears. */
export function byRole(bullets: Bullet[]): { role: string; items: Bullet[] }[] {
  const groups = new Map<string, Bullet[]>();
  for (const b of bullets) {
    const role = b.group?.trim() ?? '';
    const items = groups.get(role);
    if (items) items.push(b);
    else groups.set(role, [b]);
  }
  return [...groups].map(([role, items]) => ({ role, items }));
}
