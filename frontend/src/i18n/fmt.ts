/** Fills {name} placeholders. Kept tiny on purpose: swapping in an i18n library later is one file. */
export function fmt(template: string, vars: Record<string, string | number>): string {
  return template.replace(/\{(\w+)\}/g, (match, key: string) => (key in vars ? String(vars[key]) : match));
}

/** Picks the singular or plural template by count. */
export function plural(n: number, one: string, other: string): string {
  return fmt(n === 1 ? one : other, { n });
}
