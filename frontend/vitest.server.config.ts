import { fileURLToPath, URL } from 'node:url';
import { defineConfig } from 'vitest/config';

/**
 * The website's own API code against a real server, not the mock backend: `npm run test:server`. The mock
 * answers what we think the server sends; this is where a difference between the two shows. The server is
 * read from SERVER_API (http://localhost:8080/api) and is written to, so never point it at the live one.
 */
export default defineConfig({
  resolve: { alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) } },
  define: {
    'import.meta.env.VITE_API_BASE_URL': JSON.stringify(
      process.env.SERVER_API ?? 'http://localhost:8080/api',
    ),
  },
  test: {
    environment: 'node',
    include: ['src/test/server/**/*.server.ts'],
    testTimeout: 60_000,
    hookTimeout: 60_000,
    fileParallelism: false,
    sequence: { concurrent: false },
  },
});
