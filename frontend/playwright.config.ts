import { defineConfig, devices } from '@playwright/test'

/**
 * End-to-end tests run against a running stack: the Vite dev server (default) or the Docker Compose web container
 * (E2E_BASE_URL=http://localhost:8180). They use the seeded demo accounts, so the API must run with the demo seed.
 */
export default defineConfig({
  testDir: './e2e',
  fullyParallel: false,
  workers: 1,
  retries: 0,
  reporter: [['list'], ['html', { open: 'never', outputFolder: 'playwright-report' }]],
  use: {
    baseURL: process.env.E2E_BASE_URL ?? 'http://localhost:5180',
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'], viewport: { width: 1440, height: 900 } } }],
})
