/**
 * A browser on a computer has no clock or home bar, so env(safe-area-inset-*) is 0 there. This writes the
 * insets of an iPhone 15 into a built copy of the site: node e2e/phone-edges.mjs dist
 */
import { readdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

const root = process.argv[2] ?? 'dist';
let changed = 0;
for (const name of readdirSync(root, { recursive: true })) {
  if (!/\.(css|js|html)$/.test(name)) continue;
  const file = join(root, name);
  const before = readFileSync(file, 'utf8');
  const after = before
    .replace(/env\(safe-area-inset-top(,[^()]*)?\)/g, '59px')
    .replace(/env\(safe-area-inset-bottom(,[^()]*)?\)/g, '34px');
  if (after === before) continue;
  writeFileSync(file, after);
  changed += 1;
}
console.log(`${changed} files now have the edges of an iPhone.`);
if (changed === 0) process.exit(1);
