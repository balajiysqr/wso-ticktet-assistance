import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: './e2e',
  use: {
    baseURL: process.env['WSO_E2E_URL'] || 'http://127.0.0.1:4200',
    launchOptions: process.env['WSO_CHROMIUM'] ? { executablePath: process.env['WSO_CHROMIUM'] } : {},
    acceptDownloads: true
  }
});
