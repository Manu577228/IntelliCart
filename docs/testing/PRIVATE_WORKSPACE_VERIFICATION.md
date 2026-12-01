# Private workspace baseline verification

See the [local completion verification](LOCAL_COMPLETION_VERIFICATION.md) for the later account, checkout and Ollama checks.

Run on 1 December 2026 in Asia/Kolkata on macOS arm64 using Java 21, Maven, Node 24, Chromium, Docker Desktop, PostgreSQL 16 and k6. Account and shopping records in these checks came from synthetic fixtures.

| Check | Result |
| --- | --- |
| Backend | 35 Java tests passed with zero skipped. PostgreSQL applied Flyway V1–V4 on a clean instance and reapplied with zero pending migrations. |
| Frontend | TypeScript and Vite production build passed. Vitest passed all 18 checks across four files. |
| Browser and HTTP | All 9 Playwright checks passed against the PostgreSQL Compose stack. A fresh browser recovered saved inventory and plans after sign-in. |
| Collaboration | Real PostgreSQL tests cover concurrent invitation redemption, cross-household isolation, and item and fee allocations. A browser check verifies that a newly invited member can see explicitly shared group preferences. |
| Approval and spend | Browser HTTP checks verify stale workspace headers, member role restrictions, idempotent simulation and isolation of user-entered spending from simulated receipts. |
| Assistant | Fixture checks verify structured OpenAI request and response validation. Browser HTTP checks cover streamed replies, user-private history and deletion. |
| Swiggy | All 13 provider contract tests passed. Mobile browser fixture verification exercised Food/Instamart cart inspection, Dineout and Scenes with no axe WCAG A or AA violations in the reviewed state. |
| Demo regression | Existing synthetic browser flow, mobile dashboard axe check, offline shell reload and reconnect passed. A separate no-database demo run passed six checks and skipped the three tests that require PostgreSQL. |

The provider tests use local synthetic responses. Live OpenAI and Swiggy account validation require authorized credentials or consent. The developer account and checkout deployment requirements are described in the [private workspace runbook](../deployment/PRIVATE_WORKSPACE.md) and [checkout runbook](../deployment/SWIGGY_CHECKOUT.md). The new local stack publishes only a loopback web port.

## Signed-in dashboard benchmark

A disposable Compose stack seeded a private project with a synthetic account, a pantry lot and a meal plan. k6 sent a 15-second workload at 20 requests per second through Nginx to `GET /api/household/dashboard` using the fixture session cookie and household context. The reported HTTP metrics exclude the setup requests.

| Requests | Errors | Throughput | p50 | p95 | p99 | Dropped iterations |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 301 | 0.00% | 19.89 req/s | 8.78 ms | 11.02 ms | 12.58 ms | 0 |

[Raw signed-in k6 summary](../evidence/k6-private-dashboard.json) · [Original synthetic benchmark](VERIFICATION.md) · [Benchmark reproduction](../../benchmarks/README.md).

## Reproduction

```sh
mvn -f backend/pom.xml verify
npm --prefix frontend ci
npm --prefix frontend test
npm --prefix frontend run build
npm --prefix e2e ci
npm --prefix e2e exec -- playwright install chromium
OPENAI_API_KEY= INTELLICART_OPENAI_MODEL= INTELLICART_PORT=5182 docker compose -p intellicart-verify up --build --wait
INTELLICART_E2E_URL=http://localhost:5182 INTELLICART_E2E_PERSISTENT=1 npm --prefix e2e test
INTELLICART_BENCH_URL=http://127.0.0.1:5182 k6 run --summary-export=/tmp/intellicart-private-k6.json benchmarks/private-dashboard.js
docker compose -p intellicart-verify down
```

The OpenAPI document lists 61 paths for the account, synthetic and signed-in APIs. Authenticated Swiggy routes and their sources are documented in the [integration research](../research/SWIGGY_MCP_CAPABILITIES.md).
