/// <reference types="vitest/config" />
import { fileURLToPath, URL } from 'node:url';
import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { defineConfig, loadEnv } from 'vite';
import { cspPlugin } from './csp';
import { previewPlugin } from './preview';
import { keptShape } from './shape';
import { speedupsPlugin } from './speedups';

// The dev server proxies /api to a running gateway unless mock mode is on, in which case the
// MSW service worker answers every /api request in the browser.
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '');
  const gateway = env.VITE_GATEWAY_URL || 'http://localhost:8080';
  return {
    // GitHub Pages serves the app under /<repo>/; VITE_BASE_PATH sets it there and stays "/" elsewhere.
    base: env.VITE_BASE_PATH || '/',
    define: { __KEPT_SHAPE__: JSON.stringify(keptShape()) },
    plugins: [
      react(),
      tailwindcss(),
      cspPlugin(env.VITE_API_BASE_URL),
      speedupsPlugin(env.VITE_API_BASE_URL),
      previewPlugin(env.VITE_SITE_URL),
    ],
    resolve: {
      alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) },
    },
    server: {
      port: 5173,
      proxy: env.VITE_API_MOCK === 'true' ? undefined : { '/api': { target: gateway, changeOrigin: true } },
    },
    build: {
      sourcemap: true,
      // Small fonts were written into the stylesheet as data: addresses, which the page's security
      // policy (csp.ts) refuses, so the browser dropped them.
      assetsInlineLimit: (file) => (/\.woff2?$/.test(file) ? false : undefined),
      rollupOptions: {
        output: {
          manualChunks: {
            react: ['react', 'react-dom', 'react-router'],
            query: ['@tanstack/react-query', 'zod'],
            markdown: ['react-markdown', 'remark-gfm'],
          },
        },
      },
    },
    test: {
      globals: true,
      environment: 'jsdom',
      setupFiles: ['./src/test/setup.ts'],
      css: false,
      restoreMocks: true,
      // A page test takes 1 to 4 s here and longer beside others on a busy machine.
      testTimeout: 15_000,
      coverage: { include: ['src/**/*.{ts,tsx}'], exclude: ['src/mocks/**', 'src/test/**'] },
    },
  };
});
