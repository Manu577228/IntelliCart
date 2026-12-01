# Original synthetic prototype verification

See the [current private workspace verification](PRIVATE_WORKSPACE_VERIFICATION.md) for the later release.

Run on 30 November 2026 on a macOS arm64 host with Java 21.0.10, Maven 3.9.12, Node 24.13.0, Docker Desktop Engine 29.9.3, and k6 2.3.0. Browser checks use Chromium and device emulation.

## Build and test results

| Check | Result |
| --- | --- |
| Maven verify and Java package | 24 passed, 0 skipped. |
| PostgreSQL and Flyway | Testcontainers brought up PostgreSQL 16 and applied V1 to an empty schema. The Compose service started with the postgres profile. |
| MCP contract coverage | 9 of the Java tests exercise OAuth registration and PKCE, token rotation, tool validation, address selection, auth failures and safe retries against local fixtures. |
| Frontend | TypeScript/Vite production build passed. Vitest and React Testing Library passed 11 tests. |
| Browser flows | 6 passed through the built Vite preview and again through the Docker Nginx proxy. |
| Accessibility and responsiveness | The mobile dashboard fit an iPhone 13 viewport. Its axe WCAG A and AA scan reported zero violations. Desktop and mobile navigation and mobile theme persistence were exercised. |
| PWA | Static shell reloaded offline and recovered on reconnect. API responses stay outside the service worker cache. |
| Security and concurrency | CSRF rejection, isolated sessions, stale quote rejection and concurrent idempotent receipt behavior passed. npm advisory checks reported zero vulnerabilities for both Node lockfiles after the Vitest upgrade. |
| Compose and API | Build and startup passed through the health endpoint. The browser origin served OpenAPI 3.1 with 21 documented paths. |

The first browser run exposed a contrast defect, and the stronger offline reload test exposed varied request headers on cached assets. The final suites exercised the corrections. GitHub-hosted CI and hosted provider staging remain to be exercised after publication. Axe results apply to the tested viewport and route.

## Loopback benchmark

k6 sent a constant arrival workload through the local Compose browser proxy to `GET /api/demo/dashboard`. The run targeted 20 requests per second for 15 seconds, with eight preallocated virtual users and a maximum of 16. Virtual users reused synthetic session cookies.

| Requests | Error rate | Throughput | p50 | p95 | p99 | Dropped iterations |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 301 | 0.00% | 20.06 req/s | 5.24 ms | 6.80 ms | 8.72 ms | 0 |

This is a short local dashboard workload. See the [raw k6 summary](../evidence/k6-dashboard.json).

## Reproduction

From the project root run the Java and Node checks with an available Docker daemon.

```sh
mvn -f backend/pom.xml verify
npm --prefix frontend ci
npm --prefix frontend test
npm --prefix frontend run build
npm --prefix e2e ci
npm --prefix e2e exec -- playwright install chromium
npm --prefix e2e test
npm --prefix frontend audit
npm --prefix e2e audit
```

Run the browser suite and benchmark through Compose.

```sh
INTELLICART_PORT=5181 docker compose up --build --wait
curl --fail http://localhost:5181/api/health
INTELLICART_E2E_URL=http://localhost:5181 npm --prefix e2e test
INTELLICART_BENCH_URL=http://127.0.0.1:5181 k6 run --summary-export=/tmp/intellicart-k6.json benchmarks/dashboard.js
```

## Live verification boundary

The optional gateway was checked against official public metadata and documented schemas. Real OAuth completion, account-scoped capability discovery, and live query responses are pending account-owner sign-in. [Local read-only verification](../research/SWIGGY_MCP_CAPABILITIES.md#local-authenticated-verification).
