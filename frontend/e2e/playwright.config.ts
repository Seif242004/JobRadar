import { defineConfig, devices } from '@playwright/test';

/**
 * The site in Safari's engine at iPhone size, signed in against a real server: `npm run test:phone`
 * (README.md here says what has to be running). Chromium at laptop size looks at the same screens.
 */
export default defineConfig({
  testDir: '.',
  testMatch: '**/*.phone.ts',
  outputDir: './results',
  timeout: 300_000,
  workers: 1,
  reporter: [['list']],
  use: {
    baseURL: process.env.SITE ?? 'http://localhost:4173',
    serviceWorkers: 'block',
    colorScheme: 'dark',
    locale: 'en-GB',
    timezoneId: 'Africa/Cairo',
    actionTimeout: 8_000,
    permissions: [],
  },
  projects: [
    {
      name: 'iphone',
      use: { ...devices['iPhone 15'], viewport: { width: 393, height: 852 }, deviceScaleFactor: 2 },
    },
    {
      // The same engine on a laptop, for the layouts a phone never shows.
      name: 'laptop',
      use: { ...devices['Desktop Safari'], viewport: { width: 1366, height: 860 }, deviceScaleFactor: 1 },
    },
  ],
});
