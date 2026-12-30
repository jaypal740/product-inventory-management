import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: 'tests',
  // The tests share one database and build on each other's imports.
  workers: 1,
  use: {
    baseURL: process.env.BASE_URL ?? 'http://localhost:8090',
    // West of UTC, a purchase date parsed as midnight UTC would show as the day before.
    timezoneId: 'America/Los_Angeles',
    trace: 'retain-on-failure',
  },
});
