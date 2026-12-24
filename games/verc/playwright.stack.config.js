import { defineConfig } from '@playwright/test';

// Against the whole local platform (docker-compose.platform.yml): STACK_URL=http://localhost:8088 npm run test:stack
export default defineConfig({
  testDir: 'tests/stack',
  timeout: 240000,
  fullyParallel: true,
  use: { actionTimeout: 15000, baseURL: process.env.STACK_URL || 'http://localhost:8088', viewport: { width: 390, height: 844 }, hasTouch: true, deviceScaleFactor: 2 },
});
