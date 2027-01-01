// Run: node --test deploy/cloudflare/*.test.mjs
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { chmodSync, mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';

const script = fileURLToPath(new URL('./choose-address.sh', import.meta.url));
const DIRECT = 'https://server.example/api';

/** Runs the script with a curl that always gives this answer. */
function choose(proxy, { code = 200, route = 'cloudflare' } = {}) {
  const curl = join(mkdtempSync(join(tmpdir(), 'choose-')), 'curl');
  writeFileSync(curl, `#!/bin/sh\nprintf 'HTTP/2 ${code}\\r\\nX-JobRadar-Route: ${route}\\r\\n\\r\\ncode=${code}'\n`);
  chmodSync(curl, 0o755);
  const run = spawnSync('bash', [script, DIRECT, proxy], {
    encoding: 'utf8',
    env: { ...process.env, CURL: curl, CHOOSE_TRIES: '1', CHOOSE_WAIT: '0' },
  });
  return { status: run.status, out: run.stdout.trim() };
}

test('without a Worker the site calls the server itself', () => {
  assert.deepEqual(choose(''), { status: 0, out: `address=${DIRECT}` });
});

test('takes the Worker address however it was copied', () => {
  for (const typed of [
    'https://jobradar.me.workers.dev',
    'https://jobradar.me.workers.dev/',
    'https://jobradar.me.workers.dev/api/',
    ' jobradar.me.workers.dev\n',
    'http://jobradar.me.workers.dev',
  ]) {
    assert.deepEqual(choose(typed), { status: 0, out: 'address=https://jobradar.me.workers.dev/api' }, typed);
  }
});

test('a server that is still starting is no reason to stop', () => {
  assert.equal(choose('https://jobradar.me.workers.dev', { code: 503 }).status, 0);
});

test('publishes nothing for an address that is not the Worker, does not answer, or is no address', () => {
  for (const [typed, answer] of [
    ['https://jobradar.me.workers.dev', { route: 'none' }],
    ['https://jobradar.me.workers.dev', { code: 502 }],
    ['https://jobradar.me.workers.dev/x?y', {}],
    ['https://a b;echo c', {}],
  ]) {
    assert.deepEqual(choose(typed, answer), { status: 1, out: '' }, typed);
  }
});
