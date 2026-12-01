import { defineConfig, devices } from '@playwright/test';

const webUrl = process.env.INTELLICART_E2E_URL ?? 'http://localhost:4173';
const apiUrl = 'http://127.0.0.1:18080';

export default defineConfig({
  testDir: './tests',
  fullyParallel: true,
  workers: 2,
  retries: process.env.CI ? 1 : 0,
  reporter: [['list'], ['json', { outputFile: 'test-results/results.json' }]],
  use: { baseURL: webUrl, trace: 'retain-on-failure', screenshot: 'only-on-failure' },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
  webServer: process.env.INTELLICART_E2E_URL ? undefined : [
    {
      command: 'java -jar ../backend/target/intellicart-api-0.1.0-SNAPSHOT.jar --server.port=18080 --server.address=127.0.0.1',
      env: { SPRING_PROFILES_ACTIVE: 'demo', INTELLICART_MCP_ENABLED: 'false' },
      url: apiUrl + '/actuator/health',
      timeout: 40_000
    },
    {
      command: 'npm --prefix ../frontend run preview -- --host 127.0.0.1 --port 4173 --strictPort',
      env: { INTELLICART_API_PROXY: apiUrl },
      url: 'http://127.0.0.1:4173',
      timeout: 25_000
    }
  ]
});
