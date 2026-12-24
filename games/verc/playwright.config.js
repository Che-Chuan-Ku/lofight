import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: 'tests/e2e',
  timeout: 600000,
  fullyParallel: true,
  workers: 3,
  use: { baseURL: 'http://localhost:4175', viewport: { width: 390, height: 844 }, hasTouch: true, deviceScaleFactor: 2 },
  webServer: { command: 'VITE_DEBUG=1 VITE_API_MOCK=true npx vite build --outDir dist-e2e && npx vite preview --outDir dist-e2e --strictPort', url: 'http://localhost:4175/verc/', reuseExistingServer: false },
});
