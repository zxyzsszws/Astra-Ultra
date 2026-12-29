import { defineConfig } from '@playwright/test'

const deployed = process.env.ASTRA_E2E_URL
const baseURL = deployed || 'http://127.0.0.1:4173'

export default defineConfig({
  testDir: './e2e',
  testMatch: '**/*.e2e.ts',
  reporter: 'list',
  use: {
    baseURL,
    channel: process.env.ASTRA_BROWSER_CHANNEL || undefined,
    screenshot: 'only-on-failure'
  },
  webServer: deployed ? undefined : {
    command: 'npm run preview -- --host 127.0.0.1 --port 4173 --strictPort',
    url: baseURL,
    reuseExistingServer: false
  }
})
