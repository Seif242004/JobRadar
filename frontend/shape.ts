import { createHash } from 'node:crypto';
import { readdirSync, readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

/**
 * A mark for the shape of what the app keeps in the browser between visits (src/lib/lastSeen.ts). It covers the
 * files that say what the server's answers look like and under which keys they are kept, so it changes only when
 * one of those does, not with every published version.
 */
export function keptShape(): string {
  const src = fileURLToPath(new URL('./src/', import.meta.url));
  const files = readdirSync(`${src}api`)
    .filter((file) => file.endsWith('.ts') && !file.endsWith('.test.ts'))
    .sort()
    .map((file) => `api/${file}`);
  const hash = createHash('sha256');
  for (const file of [...files, 'lib/lastSeen.ts']) hash.update(file).update(readFileSync(src + file));
  return hash.digest('hex').slice(0, 12);
}
