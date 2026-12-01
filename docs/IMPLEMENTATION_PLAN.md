# IntelliCart implementation plan

## Product behavior

A household enters an isolated demo, reviews perishables, and plans dinners using food already on hand. IntelliCart turns the inventory shortfall into a grocery list, checks integer-paise costs and pack sizes, and asks for approval of a specific simulated quote. A confirmed simulation updates the demo activity without using a merchant or collecting a payment. A separate settings area exposes local read-only Swiggy access when configured.

## Milestones and acceptance

| Stage | Acceptance |
| --- | --- |
| Understand | Read official Swiggy pages and tool references, record data, consent, and deployment boundaries, and review HydroGrid's repository structure and evidence practices. |
| Plan | Document domain boundaries, initial schema, threat model, proof required for every user-facing claim, and local versus live behavior. |
| Foundation | Build the Java 21 service and Vite client, provide repeatable Flyway migrations, test automation and a loopback Compose entry point. |
| Core | Exercise a pantry-aware plan, missing quantities, exact pack selection, integer pricing, and a synthetic order with mandatory review, explicit approval and idempotent confirmation. |
| Commerce | Discover only allowlisted, verified public MCP tools, obtain user consent and credentials via OAuth, and test normalized failures with local contracts. Record real auth as pending until an account owner completes the flow. |
| Assistant | Parse supported natural-language requests, ask for missing essentials, and show the constraints used to prepare results. Keep checkout decisions in code. |
| Advanced | Verify local split arithmetic, expense settlement, replenishment evidence and activity-based charts. |
| Polish | Check desktop and mobile, keyboard focus, reduced motion, accessible contrast, offline status and reset. |
| Verify | Run Maven, Vitest, Playwright and an IntelliCart-only k6 workload. Record actual counts and environment limits. |
| Prepare delivery | Document startup, deployment, rollback, and submission materials. Public publication and production access require separate approvals. |

## Work ownership

Backend owns the domain APIs, tenant boundaries and deterministic algorithms. Frontend owns the end-user flow, accessibility and typed API usage. Integration owns source research, OAuth and Swiggy contracts. Release engineering owns repository setup, CI, runbooks, benchmarks and integrated evidence. API changes are coordinated before adding consumers.

## Alternatives

A distributed backend would make inventory and approvals harder to coordinate at prototype scale. A modular monolith gives the workflow one authorization boundary and simplifies local reproduction. Deterministic parsing and small recipe fixtures make the first slice inspectable. A model-backed assistant requires an additional provider, privacy review and quality evaluation. A same-origin proxy preserves browser cookie semantics without a permissive CORS policy.
