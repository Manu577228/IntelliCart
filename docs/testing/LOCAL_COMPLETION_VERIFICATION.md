# Local completion verification

Run on 1 December 2026 in Asia/Kolkata against macOS arm64, Java 21, Node 24, Chromium, Docker Desktop, PostgreSQL 16, Mailpit and Ollama. The application and checkout test records use synthetic data.

| Check | Result |
| --- | --- |
| Java build and tests | 49 passed, 0 skipped. Flyway validated and applied all six migrations in Testcontainers. |
| React production build and tests | Build passed. 25 Vitest checks passed. |
| Integrated Playwright | 13 passed with the local model enabled. Coverage includes verified signup, recovery, old session revocation, household invitations, saved planning, privacy scope and the complete demo flow. |
| Email | Actual SMTP delivery reached the isolated Mailpit inbox. Tests covered purpose, expiry, reissue, one-time atomic use, an identical recovery response and revoked sessions. |
| Local model | Ollama 0.40.19 ran Qwen2.5 1.5B locally. A real model result was parsed as a preview. A first test exposed an omitted dairy exclusion. The final run preserved the declared exclusion and budget through deterministic checks and left the saved plan empty. No cloud inference credentials were used. |
| Swiggy checkout rehearsal | Covered explicit approval, exact price and address checks, key replay and collision, changed or expired quotes, missing Cash, partial fulfillment, lost acknowledgement and read-only receipt recovery. Mobile checkout axe WCAG A and AA fixture checks reported no violations on the reviewed screen. |
| Swiggy live | Account-authorized Instamart `get_addresses`, `search_products` and `get_cart` returned successfully. Food, Dineout and Scenes use contract fixtures for verification. [Redacted evidence](../evidence/SWIGGY_LIVE_READ.md). |

The provider checkout rehearsal uses fixture transport only. The documented Food and Instamart writes accept no precondition to bind the checkout to the reviewed cart and total, so actual placement remains disabled. No real purchase or external account email was sent during these checks. [Checkout runbook](../deployment/SWIGGY_CHECKOUT.md).

## Signed-in dashboard benchmark

The fixture setup used a verified account, one pantry lot and a meal plan. A 15-second k6 run targeted 20 requests per second and measured only signed-in dashboard requests through Nginx in the table.

| Requests | Errors | Throughput | p50 | p95 | p99 | Dropped iterations |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 301 | 0.00% | 19.57 req/s | 7.66 ms | 10.52 ms | 12.41 ms | 0 |

[Raw k6 summary](../evidence/k6-verified-dashboard.json) · [Benchmark reproduction](../../benchmarks/README.md) · [Prior workspace baseline](PRIVATE_WORKSPACE_VERIFICATION.md).

## Reproduction

```sh
mvn -f backend/pom.xml verify
npm --prefix frontend ci
npm --prefix frontend test
npm --prefix frontend run build
npm --prefix e2e ci
npm --prefix e2e exec -- playwright install chromium
```

Follow the [local model setup](../deployment/PRIVATE_WORKSPACE.md#optional-model-based-assistant) to start an isolated PostgreSQL Compose stack with Mailpit and locally downloaded model weights. Use an app port that matches the email link origin. The recommended verification ports are 5182 for the app and 8026 for Mailpit.

```sh
INTELLICART_E2E_URL=http://localhost:5182 INTELLICART_E2E_MAIL_URL=http://127.0.0.1:8026 INTELLICART_E2E_PERSISTENT=1 INTELLICART_E2E_MODEL=1 npm --prefix e2e test
INTELLICART_BENCH_URL=http://127.0.0.1:5182 INTELLICART_BENCH_MAIL_URL=http://127.0.0.1:8026 k6 run --summary-export=/tmp/intellicart-local-k6.json benchmarks/private-dashboard.js
```

The browser-facing OpenAPI contract has 70 paths. [API reference](../architecture/PRIVATE_API.md) · [Identity email safeguards](../security/ACCOUNT_EMAIL.md).
