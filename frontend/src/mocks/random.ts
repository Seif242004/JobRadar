/** Deterministic PRNG (mulberry32) so the sample data is the same on every load and in tests. */
export function rng(seed: number) {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

export const pick = <T>(r: () => number, list: readonly T[]): T => list[Math.floor(r() * list.length)] as T;

/** UUID-shaped ids that are stable for a given seed and index. */
export function mockId(prefix: string, n: number): string {
  const hex = (n * 2654435761).toString(16).padStart(8, '0').slice(-8);
  return `${hex}-${prefix.padEnd(4, '0').slice(0, 4)}-7000-8000-${String(n).padStart(12, '0')}`;
}
