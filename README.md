![IntelliCart banner](docs/evidence/project-banner.svg)

[![Java 21](https://img.shields.io/badge/Java-21-9d441c)](https://openjdk.org/projects/jdk/21/) [![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.5.16-426b56)](https://spring.io/projects/spring-boot) [![React 19](https://img.shields.io/badge/React-19-275f83)](https://react.dev/) [![PostgreSQL 16](https://img.shields.io/badge/PostgreSQL-16-41698c)](https://www.postgresql.org/docs/16/) [![MCP](https://img.shields.io/badge/MCP-read--only-704d78)](https://modelcontextprotocol.io/) [![License: MIT](https://img.shields.io/badge/License-MIT-fee1c7)](LICENSE)

IntelliCart is a household commerce application by [Manu Bharadwaj](https://github.com/Manu577228). It answers what to cook, what ingredients to buy, and how much the trip will cost. A signed-in workspace persists household stock, meal plans and shared expenses. A separate browser demo combines sample pantry stock, dated recipes, integer-paise pricing and approval-based simulated checkout. The optional localhost integration reads Swiggy Food, Instamart, Dineout and Scenes.

## Project video

https://github.com/user-attachments/assets/5346bac1-8d8b-4bc6-b5af-dde44d665fd6

## Run locally

### Docker Desktop or Docker Engine with Compose

```sh
docker compose up --build --wait
curl --fail http://127.0.0.1:5173/api/health
```

Open [localhost:5173](http://localhost:5173), choose **Try the demo**, then open **Meal Planner**. Set your days, servings, diet and budget. From the shopping list follow **Find best prices**, select **Optimize shopping list**, and prepare the cart for review. Check the items, fees and synthetic delivery details before approving the quote and simulating checkout. Reset the session from Settings. Select **Sign in or create an account** on the landing page to start a persistent household, or open an invitation link from an existing household. Open the local Mailpit inbox at port 8025 for verification and password-reset links. [Private workspace setup](docs/deployment/PRIVATE_WORKSPACE.md).

### Native development

Install Java 21, Maven 3.9 and Node 24 LTS. From the repository root, prepare the build and start these processes in two terminals.

```sh
mvn -f backend/pom.xml -DskipTests package
java -jar backend/target/intellicart-api-0.1.0-SNAPSHOT.jar --server.address=127.0.0.1
```

```sh
npm --prefix frontend ci
npm --prefix frontend run dev
```

The default backend profile serves the session-based demo. Compose starts PostgreSQL 16, applies Flyway, and enables both the demo and signed-in households. See [deployment and troubleshooting](docs/deployment/DEPLOYMENT.md) for port overrides, configuration and rollback.

## Demo walkthrough

[Signed-in household screenshot](docs/screenshots/private-household.png).

![IntelliCart demo dashboard](docs/screenshots/dashboard-desktop.png)

[Animated shopping flow](docs/screenshots/synthetic-shopping-flow.gif) · [Mobile dashboard, meal plan and receipts](docs/screenshots/).

## Product status

| Module | Prototype behavior | Further work |
| --- | --- | --- |
| Household | Persistent accounts, email ownership verification, password reset and session revocation, expiring household invitations, preferences and exports. | Public registration delivery and administrative data lifecycle. |
| Assistant | Deterministic intents and optional Ollama or OpenAI extraction, scoped saved history and a streamed response. | Live OpenAI credentials and production provider configuration. |
| Pantry | Shared database inventory, expiry alerts, durable quantity adjustments and replenishment. | Sustained high-load verification. |
| Planner | Shared saved plans, inventory and expiry awareness, diet, curated allergen exclusions, prep limits and shopping lists. | Sourced nutrition catalog and whole-week global optimization. |
| Budget | Exact minimum cost per ingredient in the synthetic catalog. Priority across ingredients is heuristic. | Verified stock-aware optimization and supported substitutions. |
| Simulated commerce | Versioned household simulation and a separate provider checkout rehearsal with explicit quote review, duplicate suppression, partial results and history recovery. | Real placement requires provider-approved quote binding and controlled write validation. |
| Swiggy | Local OAuth, allowlisted Food and Instamart discovery and current cart inspection, Dineout availability and Scenes show discovery. | Instamart reads are live-verified. Food, Dineout and Scenes have fixture coverage. Write activation requires separate access. |
| Groups | Household groups, itemized weighted splits, fee and discount allocation, and explicitly shared meal preferences. | Additional collaboration flows and production invite delivery. |
| Analytics | User-entered household spending, budget usage, inventory activity and separate simulated receipt counts. | Measured waste reduction, meal adherence and longer-term forecasts. |

The optional live connector uses official provider brand assets only in its connection area. Food imagery is used for the demo editorial experience. All demo catalog, restaurant, price and order data is synthetic.

## Architecture

[Persistent workspaces and provider boundaries](docs/architecture/PERSISTENT_WORKSPACE.md).

![IntelliCart system context](docs/architecture/diagrams/system-context.svg)

React Router and TanStack Query use a typed same-origin API. Spring Security protects browser writes, and the modular backend keeps algorithms, approval, synthetic data and the provider adapter in distinct packages. PostgreSQL migrations establish a normalized schema for households, pantry movement, meal plans, budgets, approvals, group expenses and audit records. [Architecture and data model](docs/architecture/SYSTEM.md) · [ADRs](docs/architecture/ADRS.md) · [Rendered diagrams](docs/architecture/diagrams/).

The pack optimizer uses a quantity-based dynamic program. The meal planner evaluates each future day against the remaining pantry and prioritizes feasible recipes. Group settlement uses largest-remainder rounding and matches opposite balances. Each procedure documents its assumptions, complexity and guarantee. [Algorithm notes](docs/algorithms/ALGORITHMS.md).

## API and Swiggy

The private workspace uses authenticated `/api/household` routes with an expected household header. Account and membership routes live under `/api/account` and `/api/households`. [Private workspace API](docs/architecture/PRIVATE_API.md).

The Java API publishes a local OpenAPI 3.1 contract. Fetch it from `http://localhost:5173/openapi.json` when the stack is running. Demo data is available under `/api/demo`, including dashboard, pantry, meal plan, catalog, budget, cart, assistant, groups, forecast, analytics and session controls. Get the CSRF cookie from the same origin before a mutation and send its value as `X-XSRF-TOKEN`.

Run the documented localhost OAuth flow from **Integrations** to validate a Food, Instamart, Dineout or Scenes read. The gateway keeps credentials and remote results outside synthetic data and permits only allowlisted read tools. Public metadata and tool references are verified. Account-authorized Instamart evidence is available. Real checkout stays disabled. [Live Instamart read evidence](docs/evidence/SWIGGY_LIVE_READ.md). [Source-backed findings and login steps](docs/research/SWIGGY_MCP_CAPABILITIES.md) · [Threat model](docs/security/THREAT_MODEL.md).

## Tests and evidence

```sh
mvn -f backend/pom.xml verify
npm --prefix frontend test
npm --prefix frontend run build
npm --prefix e2e ci
npm --prefix e2e exec -- playwright install chromium
npm --prefix e2e test
```

The default browser harness starts its own demo API and preview ports from the built artifacts. Run the signed-in suite against Compose using `INTELLICART_E2E_PERSISTENT=1` and `INTELLICART_E2E_URL`. Docker is required for the Testcontainers check. The synthetic dashboard benchmark runs only on a loopback target. [Current local verification](docs/testing/LOCAL_COMPLETION_VERIFICATION.md) · [Private workspace baseline](docs/testing/PRIVATE_WORKSPACE_VERIFICATION.md) · [Original demo benchmark](docs/testing/VERIFICATION.md) · [Benchmark reproduction](benchmarks/README.md) · [Progress and traceability](docs/PROGRESS.md).

## Submission and license

The submission materials include the [project overview](docs/submission/IntelliCart-Project-Overview.pdf), [video storyboard](docs/submission/STORYBOARD.md) and [production access draft](docs/submission/PRODUCTION_ACCESS_DRAFT.md) and [verified submission checklist](docs/submission/SUBMISSION_CHECKLIST.md). Public prototype and repository links depend on publication approval. See the verified local workflow and remaining release criteria before presenting the demo.

IntelliCart is released under the [MIT License](LICENSE). Provider brands and official graphics are subject to their own terms. Inter and Manrope are bundled with their [font licenses](frontend/public/fonts/). The built-in ImageGen photographs and their prompts are documented in [image assets](docs/evidence/IMAGE_ASSETS.md). HydroGrid informed the repository’s architecture, review and evidence structure. [HydroGrid reference](https://github.com/Manu577228/HydroGrid).
