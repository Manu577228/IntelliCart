> [!CAUTION]
> ![CAUTION](https://img.shields.io/badge/CAUTION-D32F2F?style=for-the-badge) ![NOTE — BACKEND COLD START](https://img.shields.io/badge/NOTE%20%E2%80%94%20BACKEND%20COLD%20START-FFD600?style=for-the-badge&labelColor=FFD600&color=FFD600)
>
> **IntelliCart uses Render's free tier for the backend and Neon's free tier for PostgreSQL in the persistent environment.** After inactivity, Render may spin down the backend and Neon may suspend its database compute.
>
> The first request may take **30 seconds to 1 minute or longer** while the backend wakes up. Database-backed features may experience additional latency while Neon resumes.
>
> Please allow extra time for the application to load. Subsequent requests should respond faster once the services are awake. These initial delays are hosting limitations, not necessarily application errors.

![IntelliCart banner](docs/evidence/project-banner.svg)

# IntelliCart — Intelligent Household Commerce

[![Java 21](https://img.shields.io/badge/Java-21-E76F00?logo=openjdk)](https://openjdk.org/projects/jdk/21/) [![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.5.16-6DB33F?logo=springboot)](https://spring.io/projects/spring-boot) [![React](https://img.shields.io/badge/React-19-087EA4?logo=react)](https://react.dev/) [![TypeScript](https://img.shields.io/badge/TypeScript-5.9-3178C6?logo=typescript)](https://www.typescriptlang.org/) [![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-4169E1?logo=postgresql)](https://www.postgresql.org/) [![MCP](https://img.shields.io/badge/MCP-read--only-8B5CF6)](https://modelcontextprotocol.io/) [![License](https://img.shields.io/badge/License-MIT-green)](LICENSE)

**Plan smarter. Shop better. Live effortlessly.**

An independent household commerce platform created by [Manu Bharadwaj](https://github.com/Manu577228), combining pantry intelligence, meal planning, shopping optimization, household collaboration, expense management and consent-driven commerce discovery.

[Live public demo](https://intellicart-rho.vercel.app) · [Source code](https://github.com/Manu577228/IntelliCart) · [Architecture](docs/architecture/SYSTEM.md) · [Algorithm reference](docs/algorithms/ALGORITHMS.md) · [Security model](docs/security/THREAT_MODEL.md)

> **Integration status — 2 December 2026:** The developer reports that the Swiggy Builders Club application has been submitted. Hosted Swiggy authorization and production integration remain pending. The public deployment is a synthetic demo. Persistent account functionality and email configuration have been exercised separately in staging; successful end-to-end email delivery has not been independently established. IntelliCart is an independent project, not an official Swiggy product or endorsement.

## Project videos

### Latest product demonstration

https://github.com/user-attachments/assets/ab45c86b-ebed-4728-9c52-54f6026aed8e

[▶ Watch the IntelliCart product demo (Google Drive)](https://drive.google.com/file/d/1V6xIGoL_klD2oZr4cZCIxQXRrD5BSTob/view?usp=drivesdk)

A short narrated walkthrough with subtitles covering pantry intelligence, meal planning, grocery pack optimization, cart review and simulated checkout. Hosted Swiggy authorization and production integration remain pending.

### Nova — general project introduction

https://github.com/user-attachments/assets/5346bac1-8d8b-4bc6-b5af-dde44d665fd6

![IntelliCart demo dashboard](docs/screenshots/dashboard-desktop.png)

[Signed-in household screenshot](docs/screenshots/private-household.png) · [Animated shopping flow](docs/screenshots/synthetic-shopping-flow.gif) · [Screenshot collection](docs/screenshots/)

## Contents

- [Vision and problem](#vision-and-problem)
- [Capabilities and maturity](#capabilities-and-maturity)
- [User journey](#user-journey)
- [System architecture](#system-architecture)
- [Frontend architecture](#frontend-architecture)
- [Backend architecture](#backend-architecture)
- [Data architecture](#data-architecture)
- [Algorithms and correctness](#algorithms-and-correctness)
- [Commerce approval protocol](#commerce-approval-protocol)
- [Household identity and collaboration](#household-identity-and-collaboration)
- [Assistant architecture](#assistant-architecture)
- [Swiggy MCP integration](#swiggy-mcp-integration)
- [API contracts](#api-contracts)
- [Security and privacy](#security-and-privacy)
- [Getting started](#getting-started)
- [Deployment architecture](#deployment-architecture)
- [Testing and verification](#testing-and-verification)
- [Troubleshooting](#troubleshooting)
- [Release roadmap](#release-roadmap)
- [Documentation index](#documentation-index)

## Vision and problem

Households repeatedly make interconnected decisions: what ingredients remain, what will expire, what to cook, what to buy, how to stay within budget and how to share expenses. Treating each as an independent task creates duplicated effort. IntelliCart connects them through an inventory-aware planning pipeline rather than treating shopping as an isolated search box.

The core design principle is **plan before purchasing**. A meal plan produces ingredient requirements; pantry stock reduces those requirements; pack optimization prices the remaining shortages; a reviewed quote makes the cost visible before any simulated confirmation. Household records and external provider requests remain separate.

```mermaid
flowchart LR
 A[Pantry inventory] --> C[Meal planning]
 B[Preferences and budget] --> C
 C --> D[Ingredient shortages]
 D --> E[Pack optimization]
 E --> F[Review quote]
 F --> G[Simulated receipt]
 G --> H[Household insights]
 classDef green fill:#DCFCE7,stroke:#16A34A,color:#14532D
 classDef purple fill:#EDE9FE,stroke:#7C3AED,color:#3B0764
 classDef orange fill:#FFEDD5,stroke:#EA580C,color:#7C2D12
 class A,B green
 class C,D,E purple
 class F,G,H orange
```

## Capabilities and maturity

| Module | Implemented behavior | Boundary / remaining work |
|---|---|---|
| Household | Persistent accounts, invitations, preferences, exports, email verification and reset flows | Public account enrollment and delivery verification |
| Pantry | Shared stock, expiry alerts, movement history, replenishment | Sustained load testing |
| Meal planner | Diet, preparation time, curated allergens, budget and inventory constraints | Global weekly optimum and sourced nutrition catalog |
| Shopping | Exact fixed-catalog pack selection per ingredient | Verified stock limits and substitutions |
| Commerce | Quote review, version checks, duplicate suppression, simulated receipts and provider rehearsal | Real writes disabled |
| Assistant | Deterministic intents, optional Ollama/OpenAI extraction, opt-in history | Production model credentials and configuration |
| Groups | Weighted itemized expenses, fee and discount allocation, settlement | Further collaboration and invite delivery |
| Analytics | Recorded spending, stock activity, budgets, simulation counts | Long-term measured outcomes |
| Swiggy | Local OAuth, read-only adapter, Instamart live evidence | Hosted authorization; Food, Dineout and Scenes fixture coverage |

### Three operating boundaries

| Boundary | State | Data source |
|---|---|---|
| Browser demo | Publicly deployed | Synthetic catalog and session state |
| Signed-in household | Local Compose and separate staging | PostgreSQL household records |
| Swiggy connector | Optional local read-only flow | Authorized provider responses; hosted access pending |

No synthetic price, restaurant, receipt or order should be represented as a live Swiggy transaction.

## User journey

1. Open the public demo or start the local stack.
2. Inspect pantry stock and upcoming expiry dates.
3. Choose days, servings, dietary exclusions, preparation constraints and budget in Meal Planner.
4. Generate a feasible plan and inspect missing ingredients.
5. Open the shopping list and select **Find best prices**, then **Optimize shopping list**.
6. Prepare a cart, inspect pack quantities, costs, fees and synthetic delivery details.
7. Approve the current quote explicitly and simulate checkout.
8. Inspect receipts and analytics; reset the demo through Settings when desired.
9. In a persistent installation, create an account or redeem a household invitation to retain household records.
10. Use Integrations separately for an authorized read-only Swiggy request when configured.

## System architecture

![System context](docs/architecture/diagrams/system-context.svg)

IntelliCart uses a modular monolith: a React browser client communicates with a Java Spring Boot API through a same-origin proxy. PostgreSQL is enabled in the persistent profile. The external provider gateway is isolated from demo state. This avoids introducing distributed-service coordination into the core household workflows while preserving distinct domain boundaries.

```mermaid
flowchart TB
 U[Household member] --> W[React and TypeScript browser]
 W --> P[Same-origin proxy]
 P --> S[Spring Security and session checks]
 S --> D[Demo API]
 S --> H[Persistent household API]
 S --> G[Optional provider gateway]
 D --> DS[(Synthetic session state)]
 H --> L[Planning and household services]
 L --> DB[(PostgreSQL and Flyway)]
 G --> O[Swiggy OAuth]
 G --> M[Allowlisted MCP reads]
 classDef ui fill:#DBEAFE,stroke:#2563EB,color:#1E3A8A
 classDef api fill:#EDE9FE,stroke:#7C3AED,color:#3B0764
 classDef data fill:#DCFCE7,stroke:#16A34A,color:#14532D
 classDef ext fill:#FFEDD5,stroke:#EA580C,color:#7C2D12
 class U,W,P ui
 class S,D,H,G,L api
 class DS,DB data
 class O,M ext
```

### Design trade-offs

A modular monolith reduces deployment and transaction complexity. Its trade-off is shared process resources. Session-local demo state requires a single replica or an explicitly designed shared-session strategy. PostgreSQL provides durable relational ownership for signed-in data. Provider availability is independent of household availability, so a failed remote request should not be interpreted as a failed local planning operation.

## Frontend architecture

| Technology | Responsibility |
|---|---|
| React 19.2.6 | Component-driven UI |
| TypeScript 5.9.3 | Typed contracts and compile-time checking |
| React Router 7.18.7 | Navigation and route composition |
| TanStack Query 5.90.21 | Server-state queries and mutations |
| Vite 7.3.8 | Development server and production bundling |
| Tailwind CSS 3.4.19 | Styling |
| Framer Motion 12.34.1 | Motion |
| Lucide React | Interface icons |
| Vitest and Testing Library | Frontend tests |

```mermaid
flowchart LR
 V[Route and view] --> Q[Query or mutation]
 Q --> T[Typed HTTP client]
 T --> A[Same-origin API]
 A --> R[Structured response]
 R --> Q
 Q --> V
 SW[Service worker static shell] --> V
 classDef blue fill:#DBEAFE,stroke:#2563EB,color:#1E3A8A
 classDef violet fill:#EDE9FE,stroke:#7C3AED,color:#3B0764
 class V,Q,SW blue
 class T,A,R violet
```

The browser renders projected remote fields as text, not executable markup. Private API responses use no-store caching. The expected household identifier helps detect stale tabs but never grants membership. Server-side validation remains authoritative even when the UI disables invalid actions.

## Backend architecture

Java 21 and Spring Boot 3.5.16 provide the application runtime. Spring Security handles browser security boundaries; Spring Data JPA supports relational persistence; Flyway manages schema changes; PostgreSQL is the durable database. Maven builds and verifies the backend. Testcontainers supports PostgreSQL integration testing.

```mermaid
flowchart TB
 C[HTTP controllers] --> V[Validation and security]
 V --> P[Pantry and inventory]
 V --> M[Meal planning]
 V --> B[Budget and pack optimization]
 V --> A[Approval and simulated commerce]
 V --> G[Groups and settlement]
 V --> I[Identity and membership]
 V --> X[Provider gateway]
 M --> B
 A --> B
 I --> R[Persistent repositories]
 P --> R
 G --> R
 R --> DB[(PostgreSQL)]
 X --> O[OAuth and MCP projection]
 classDef purple fill:#EDE9FE,stroke:#7C3AED,color:#3B0764
 classDef green fill:#DCFCE7,stroke:#16A34A,color:#14532D
 classDef orange fill:#FFEDD5,stroke:#EA580C,color:#7C2D12
 class C,V,P,M,B,A,G,I purple
 class R,DB green
 class X,O orange
```

This is a conceptual component view, not a claim that each box is a separately deployed service. Domain algorithms operate on validated inputs. Household write transactions lock the household row where required to preserve stock, plan and quote consistency.

## Data architecture

The following ER diagram uses domain names; exact SQL identifiers and constraints are defined by the Flyway migrations in `backend/src/main/resources/db/migration/`.

```mermaid
erDiagram
 USER_ACCOUNT ||--o{ HOUSEHOLD_MEMBER : joins
 HOUSEHOLD ||--o{ HOUSEHOLD_MEMBER : contains
 USER_ACCOUNT ||--o{ USER_PREFERENCE : configures
 HOUSEHOLD ||--o{ PANTRY_ITEM : owns
 PANTRY_ITEM ||--o{ INVENTORY_MOVEMENT : records
 RECIPE ||--o{ RECIPE_INGREDIENT : requires
 HOUSEHOLD ||--o{ MEAL_PLAN : schedules
 HOUSEHOLD ||--o{ SHOPPING_LIST : owns
 SHOPPING_LIST ||--o{ SHOPPING_LIST_ITEM : includes
 HOUSEHOLD ||--o{ BUDGET : defines
 HOUSEHOLD ||--o{ CART_DRAFT : scopes
 CART_DRAFT ||--o{ APPROVAL_RECORD : binds
 HOUSEHOLD ||--o{ GROUP_ORDER : organizes
 GROUP_ORDER ||--o{ EXPENSE_SHARE : allocates
 GROUP_ORDER ||--o{ SETTLEMENT : reconciles
 HOUSEHOLD ||--o{ AUDIT_EVENT : scopes
```

### Data invariants

- Household ownership is checked on the server, not inferred from a client-supplied identifier.
- Composite foreign keys protect same-household relationships.
- Saved plans and carts preserve immutable JSON snapshots for reproducible review.
- A pantry or plan change invalidates the current approval.
- Simulated confirmation stores its operation key and receipt atomically in the persistent workflow.
- Monetary values are integer paise; quantities are integral grams, millilitres or counts.
- Real spending records and simulated receipt counts remain separate.

See [persistent workspace architecture](docs/architecture/PERSISTENT_WORKSPACE.md) and [schema migrations](backend/src/main/resources/db/migration/).

## Algorithms and correctness

### 1. Inventory-aware meal planning

For each requested day, filter recipes by dietary requirements, curated allergen exclusions and preparation time. Simulate consumption from eligible pantry lots in expiry order, calculate shortages and estimate pack costs. Choose a feasible candidate based on repetition, expiring stock usage, estimated price and preparation time. Repeat with the remaining simulated stock. Return a partial plan if no candidate fits.

```mermaid
flowchart TD
 A[Inventory snapshot and preferences] --> B[Filter recipe candidates]
 B --> C[Simulate earliest-expiry depletion]
 C --> D[Calculate ingredient shortages]
 D --> E[Estimate pack cost]
 E --> F{Feasible candidate?}
 F -->|Yes| G[Select next meal]
 G --> H{More days?}
 H -->|Yes| B
 H -->|No| I[Return plan]
 F -->|No| J[Return partial plan]
 classDef green fill:#DCFCE7,stroke:#16A34A,color:#14532D
 classDef purple fill:#EDE9FE,stroke:#7C3AED,color:#3B0764
 classDef amber fill:#FEF3C7,stroke:#D97706,color:#78350F
 class A,C,G,I green
 class B,D,E purple
 class F,H,J amber
```

For `D` days, `R` eligible recipes, `I` ingredients per recipe, `S` pantry lots and aggregate pricing cost `C`, the documented time bound is `O(S log S + D × R × (I × S + C))`. The planner is a feasible day-by-day heuristic, not a global weekly optimizer. Planning uses a snapshot and does not itself consume real stock. Curated allergen flags do not certify cross-contact safety.

### 2. Pack selection by dynamic programming

Given shortage `Q`, compatible pack sizes `s[i]`, prices `p[i]` and maximum pack size `M`, evaluate totals up to `Q + M - 1`. Define `dp[t]` as the minimum cost of reaching exact quantity `t`.

```text
dp[0] = 0
for t = 1 .. Q + M - 1:
    dp[t] = infinity
    for each compatible pack i:
        if t >= s[i] and dp[t - s[i]] is reachable:
            relax dp[t] using dp[t - s[i]] + p[i]
choose minimum-cost reachable t >= Q
break cost ties by smaller overbuy
reconstruct selected packs using predecessor information
```

**Illustrative example (not a live price):** a 750 g shortage with 500 g packs costing ₹55 and 250 g packs costing ₹30 is covered by one of each for ₹85. Three 250 g packs cost ₹90. Two 500 g packs cost ₹110. The algorithm compares combinations rather than relying only on unit price.

The search bound follows from the fact that an optimum with nonnegative prices can be chosen without an unnecessary final pack. With `P` variants and array length `L`, time is `O(P × L)` and space is `O(L + P)`. The guarantee applies to one ingredient, a fixed catalog and unlimited repeated pack choices. The cross-ingredient mandatory-first allocator is a heuristic, not a globally optimal knapsack solver.

### 3. Expiry and replenishment

Dated pantry lots are ordered by expiry, with unknown expiry last. The persisted schema supports expiry range queries. Consumption estimates use a bounded observation window; the forecast scans at most 250 movement records and counts distinct observation days. Sparse data limits confidence. No seasonal forecast accuracy is claimed.

### 4. Weighted expense allocation

Allocate the total in integer paise using proportional shares, then distribute residual paise by largest fractional remainder with stable ties. Compute net balances and match debtors and creditors using two max-priority queues.

Example: ₹100 split equally across three people becomes ₹33.34, ₹33.33 and ₹33.33, preserving the exact total. If the first participant paid the entire amount, the other two each owe that participant ₹33.33.

```mermaid
flowchart LR
 A[Bill and weights] --> B[Integer shares]
 B --> C[Largest remainder]
 C --> D[Net balances]
 D --> E[Match debtors and creditors]
 E --> F[Balanced settlement]
 classDef green fill:#DCFCE7,stroke:#16A34A,color:#14532D
 classDef orange fill:#FFEDD5,stroke:#EA580C,color:#7C2D12
 class A,B,C green
 class D,E,F orange
```

Time `O(N log N)`, space `O(N)`, at most `N - 1` transfers for a nonempty balanced group. This preserves balances but does not guarantee the minimum possible number of transfers.

## Commerce approval protocol

```mermaid
stateDiagram-v2
 [*] --> DRAFT
 DRAFT --> PLANNED
 PLANNED --> REVIEW_REQUIRED
 REVIEW_REQUIRED --> APPROVED: explicit consent and version match
 REVIEW_REQUIRED --> EXPIRED
 REVIEW_REQUIRED --> CANCELLED
 APPROVED --> REVIEW_REQUIRED: quote changed
 APPROVED --> EXPIRED
 APPROVED --> EXECUTING: valid operation key
 EXECUTING --> CONFIRMED: simulated receipt
 EXECUTING --> FAILED
```

1. Build a cart draft from selected items.
2. Reprice against the synthetic catalog on the server.
3. Include fees and check the budget constraint.
4. Present a versioned quote for review.
5. Require explicit approval and a matching version before execution.
6. Validate expiry and operation key.
7. Produce a simulated receipt; replaying the same operation key for the quote returns the same result.

Real transactions are not implemented by this simulated executor. Future external execution would require provider-approved quote binding, durable idempotency, reconciliation of unknown outcomes and separate write authorization. A timeout must not be treated as proof that an external purchase failed.

## Household identity and collaboration

```mermaid
sequenceDiagram
 autonumber
 actor U as Household member
 participant B as Browser
 participant A as Account API
 participant D as PostgreSQL
 participant E as Email delivery
 U->>B: Register account
 B->>A: Validated registration request
 A->>D: Store account and verification token digest
 A->>E: Request verification email
 U->>A: Redeem verification link
 A->>D: Consume purpose-bound token
 U->>A: Sign in
 A->>D: Verify credentials and session version
 A-->>B: Rotated session
 B->>A: Household request with expected household ID
 A->>D: Recheck membership and role
 A-->>B: Authorized response
```

This is the intended configured verification flow, not evidence that a hosted email reached an inbox. Password reset advances the database session version and revokes older sessions. Invitations are email-bound, digest-backed, expiring and single-use. Owners and managers may approve quotes, and the approving account confirms them. The active household ID is a stale-tab guard, not an authorization credential.

## Assistant architecture

The assistant supports deterministic intents and optional Ollama or OpenAI classification. Model output is not authoritative for prices, household membership or transactions. Recognized explicit user constraints are restored by deterministic planning logic. Saved history requires opt-in per exchange and is limited to 30 days and 50 exchanges per user per household.

```mermaid
flowchart LR
 U[User message] --> P[Intent policy]
 P --> D[Deterministic extraction]
 P --> M[Optional model classification]
 D --> V[Validated constraints]
 M --> V
 V --> A[Planning or supported action preview]
 A --> R[Response]
 classDef blue fill:#DBEAFE,stroke:#2563EB,color:#1E3A8A
 classDef purple fill:#EDE9FE,stroke:#7C3AED,color:#3B0764
 class U,P,D,V blue
 class M,A,R purple
```

Nova is the project's presentation identity; a presenter video does not establish that a real-time voice assistant is implemented. Provider tools and purchases remain outside the assistant's authority.

## Swiggy MCP integration

MCP (Model Context Protocol) provides a structured interface to provider capabilities. OAuth establishes user authorization; MCP tool calls perform separately authorized operations. IntelliCart uses an isolated gateway, explicit consent, tool allowlisting, validation and response projection. The current live connector is read-only.

```mermaid
sequenceDiagram
 autonumber
 actor U as User
 participant B as Browser
 participant G as IntelliCart gateway
 participant O as Swiggy OAuth
 participant M as Swiggy MCP
 U->>B: Connect Swiggy
 B->>G: Start authorization with CSRF protection
 G->>O: Discover metadata and register permitted redirect
 G-->>B: Authorization URL with state and S256 challenge
 B->>O: User login and consent
 O-->>G: Redirect with authorization code
 G->>O: Exchange code with original verifier
 U->>B: Select a read-only request
 B->>G: Submit explicit request
 G->>M: Validate and call allowlisted tool
 alt Successful response
 M-->>G: Structured result
 G-->>B: Projected text fields
 else Upstream failure
 M-->>G: Error or timeout
 G-->>B: Normalized error and recovery guidance
 end
```

### Capability evidence

| Provider | Evidence | Boundary |
|---|---|---|
| Instamart | Local authenticated `get_addresses`, `search_products`, `get_cart` succeeded on 1 Dec 2026 | Read-only |
| Food | Contract fixtures | Live hosted validation pending |
| Dineout | Contract fixtures | Live hosted validation pending |
| Scenes | Contract fixtures | Live hosted validation pending |

[Redacted live-read evidence](docs/evidence/SWIGGY_LIVE_READ.md) · [Provider capability research](docs/research/SWIGGY_MCP_CAPABILITIES.md) · [Official Swiggy access portal](https://mcp.swiggy.com/builders/access/)

### Hosted onboarding gates

```mermaid
flowchart TD
 A[Developer application submitted] --> B[Provider review and agreement]
 B --> C[Agreement review and e-signature]
 C --> D[Provider grants staging access]
 D --> E[Validate OAuth and authorized reads]
 E --> F[Provider production review]
 F --> G[Authorized production integration]
 classDef done fill:#DCFCE7,stroke:#16A34A,color:#14532D
 classDef pending fill:#FEF3C7,stroke:#D97706,color:#78350F
 class A done
 class B,C,D,E,F,G pending
```

The developer reports receiving a request for legal details for an MCP Integration Agreement. Signing and access issuance are not confirmed here. Proposed production redirect: `https://intellicart-rho.vercel.app/api/integrations/swiggy/callback`. It must be approved by the provider before use. No certificate, endorsement, partnership or production access is claimed. Never include personal legal details or credentials in a public repository.

## API contracts

| Route family | Purpose |
|---|---|
| `/api/demo` | Session-isolated synthetic workflows |
| `/api/account` | Account and session operations |
| `/api/households` | Membership and household operations |
| `/api/household` | Authenticated active-household operations |
| `/api/integrations/swiggy` | Separate provider integration |
| `/api/health` | Browser-origin health check |
| `/openapi.json` | Local OpenAPI 3.1 contract |

Use the [private API reference](docs/architecture/PRIVATE_API.md) and generated OpenAPI contract for exact methods, schemas and error responses. For browser mutations, first obtain the same-origin CSRF cookie and echo its value in `X-XSRF-TOKEN`. Do not disable CSRF to bypass an error.

## Security and privacy

| Threat | Design control |
|---|---|
| Cross-household access | Server membership and role checks; relational ownership |
| Cross-site request forgery | Spring Security and same-origin CSRF header |
| Session fixation | Session rotation at sign-in and sign-out |
| Old sessions after reset | Database session version revocation |
| Verification token exposure | Purpose-bound digests and single-use redemption |
| Duplicate simulated confirmation | Quote version and operation key validation |
| OAuth code interception | PKCE S256 and state validation |
| Untrusted provider content | Allowlisting and typed text projection |
| Private response caching | `Cache-Control: no-store` |
| Credential exposure | Server-side secrets; redacted logs |

These controls describe the design and do not constitute a penetration-test certification. Production rate limits, backup restoration, public email delivery and operational security require release validation. Do not persist upstream user data, log tokens, commit `.env` credentials or attempt a live purchase. See [threat model](docs/security/THREAT_MODEL.md).

## Getting started

### Prerequisites

Docker Desktop or Docker Engine with Compose is the simplest route. Native development requires Java 21, Maven 3.9 and Node 24 LTS (frontend declares Node >=22.12.0).

```bash
git clone https://github.com/Manu577228/IntelliCart.git
cd IntelliCart
docker compose up --build --wait
curl --fail http://127.0.0.1:5173/api/health
```

Open [http://localhost:5173](http://localhost:5173). Compose starts PostgreSQL 16, applies Flyway and enables both demo and signed-in household workflows. Local verification and reset emails are available through [Mailpit](http://localhost:8025). Stop services without deleting database volumes using `docker compose down`.

### Native development

Terminal 1:

```bash
mvn -f backend/pom.xml -DskipTests package
java -jar backend/target/intellicart-api-0.1.0-SNAPSHOT.jar --server.address=127.0.0.1
```

Terminal 2:

```bash
npm --prefix frontend ci
npm --prefix frontend run dev
```

The default backend profile is the session demo. Use Compose or the documented persistent configuration for PostgreSQL-backed accounts. [Private workspace setup](docs/deployment/PRIVATE_WORKSPACE.md).

### Repository navigation

```text
IntelliCart/
├── backend/          Java API, domain logic, migrations and tests
├── frontend/         React application and frontend tests
├── e2e/              Playwright browser verification
├── infrastructure/   Deployment configuration
├── benchmarks/       Reproducible benchmark tooling
├── docs/             Architecture, evidence, security and submission
├── AGENTS.md         Engineering constraints
└── README.md         Project entry point
```

## Deployment architecture

```mermaid
flowchart TB
 G[GitHub repository] --> CI[Build and verification]
 CI --> V[Vercel public frontend]
 V -->|Same-origin rewrite| R[Render demo API]
 R --> S[(Volatile demo state)]
 CI --> VP[Separate Vercel preview]
 VP --> RS[Separate Render staging API]
 RS -->|TLS JDBC| N[(Neon PostgreSQL)]
 RS --> E[Resend test email configuration]
 classDef public fill:#DBEAFE,stroke:#2563EB,color:#1E3A8A
 classDef staging fill:#EDE9FE,stroke:#7C3AED,color:#3B0764
 classDef store fill:#DCFCE7,stroke:#16A34A,color:#14532D
 class G,CI,V,R public
 class VP,RS,E staging
 class S,N store
```

Public demo: https://intellicart-rho.vercel.app. Separate staging was previously configured with PostgreSQL, Flyway and Resend. Public account access remains disabled in the last recorded check. The staging preview is intentionally not presented as a permanent public account endpoint.

### Configuration reference

| Variable | Purpose |
|---|---|
| `SPRING_PROFILES_ACTIVE` | Select persistent `postgres` profile where appropriate |
| `JDBC_DATABASE_URL` | TLS-verified JDBC URL |
| `JDBC_DATABASE_USER` | Dedicated database role |
| `JDBC_DATABASE_PASSWORD` | Secret database credential |
| `SESSION_SECURE` | Secure cookies for HTTPS hosting |
| `INTELLICART_MCP_ENABLED` | Keep false until authorized configuration is ready |
| `INTELLICART_EMAIL_PROVIDER` | Email provider selection |
| `INTELLICART_EMAIL_ENABLED` | Enable configured email delivery |
| `INTELLICART_REQUIRE_VERIFIED_EMAIL` | Require verified account email |
| `INTELLICART_SMTP_FROM` | Authorized sender |
| `INTELLICART_EMAIL_PUBLIC_ORIGIN` | Origin for account email links |
| `RESEND_API_KEY` | Server-only Resend credential |

Never copy secret values into this document. A testing sender does not establish unrestricted public email delivery. Use a verified sender domain before public enrollment. Keep staging and production databases separate. Configure Vercel API rewrites before the SPA fallback; do not merge staging-specific backend URLs into production.

### Release and rollback

Record matching frontend and backend revisions, run verification, obtain owner approval, deploy, check health and exercise fresh sessions. If rollback is required, restore matching frontend and backend artifacts. Volatile demo sessions may reset. Verify database schema compatibility before rolling back a persistent release; do not edit already-applied Flyway migrations. [Deployment guide](docs/deployment/DEPLOYMENT.md).

## Testing and verification

```bash
mvn -f backend/pom.xml verify
npm --prefix frontend test
npm --prefix frontend run build
npm --prefix e2e ci
npm --prefix e2e exec -- playwright install chromium
npm --prefix e2e test
```

The default browser harness starts its own demo API and preview ports. For the persistent suite, run against Compose using `INTELLICART_E2E_PERSISTENT=1` and `INTELLICART_E2E_URL`. Docker is required for Testcontainers. Run the synthetic benchmark only against a loopback target.

| Test category | Key assertions |
|---|---|
| Algorithms | Pack combinations, integer boundaries, stock subtraction, dietary filtering, rounding |
| State transitions | Quote version, expiry, approval, concurrent duplicate operations |
| Isolation | Independent sessions and household membership |
| Persistence | Flyway migrations and relational ownership |
| Browser | Navigation and workflow behavior |
| Provider | Contract fixtures and redacted authorized read evidence |
| Release | Health, HTTPS cookies, no-store responses, matching revisions |

[Local completion verification](docs/testing/LOCAL_COMPLETION_VERIFICATION.md) · [Private workspace verification](docs/testing/PRIVATE_WORKSPACE_VERIFICATION.md) · [Benchmark evidence](docs/testing/VERIFICATION.md) · [Benchmark reproduction](benchmarks/README.md)

No fresh test execution or production audit is implied by this documentation revision. The cited evidence describes prior verification.

## Troubleshooting

| Symptom | Action |
|---|---|
| Port occupied | Set `INTELLICART_PORT` for Compose; check callback origin compatibility |
| Browser network error | Check health and proxy target |
| HTTP 403 on mutation | Refresh same-origin CSRF cookie and header |
| Account unavailable | Public demo intentionally disables accounts; use configured persistent environment |
| Email not received | Check delivery configuration, authorized sender and recipient restrictions |
| Database authentication error | Check role and credentials; existing volumes retain original credentials |
| OAuth rejected | Check provider authorization and exact redirect allowlisting |
| Provider timeout | Follow normalized retry/reconnect guidance; never assume a transaction outcome |

Do not delete a persistent volume to fix authentication without verifying that its data is disposable.

## Release roadmap

- [x] Public synthetic demonstration deployed
- [x] Local persistent household implementation
- [x] Local authorized Instamart read evidence
- [x] Developer application submitted (developer-reported)
- [ ] Agreement signed and provider access issued
- [ ] End-to-end hosted email verification and password reset
- [ ] Public account release after security and operational checks
- [ ] Hosted OAuth and authorized MCP staging validation
- [ ] Provider production approval and permitted live read validation
- [ ] Separate authorization and safety validation for any future real writes

The roadmap is a set of release gates, not a promise of provider approval or delivery dates.

## Documentation index

| Topic | Reference |
|---|---|
| System architecture | [SYSTEM.md](docs/architecture/SYSTEM.md) |
| Persistent workspace | [PERSISTENT_WORKSPACE.md](docs/architecture/PERSISTENT_WORKSPACE.md) |
| Architecture decisions | [ADRs](docs/architecture/ADRS.md) |
| Rendered diagrams | [Diagram collection](docs/architecture/diagrams/) |
| Algorithms | [ALGORITHMS.md](docs/algorithms/ALGORITHMS.md) |
| Private API | [PRIVATE_API.md](docs/architecture/PRIVATE_API.md) |
| Security | [THREAT_MODEL.md](docs/security/THREAT_MODEL.md) |
| Provider research | [SWIGGY_MCP_CAPABILITIES.md](docs/research/SWIGGY_MCP_CAPABILITIES.md) |
| Deployment | [DEPLOYMENT.md](docs/deployment/DEPLOYMENT.md) |
| Project overview | [PDF](docs/submission/IntelliCart-Project-Overview.pdf) |
| Video | [Storyboard](docs/submission/STORYBOARD.md) |
| Submission | [Checklist](docs/submission/SUBMISSION_CHECKLIST.md) |
| Progress | [PROGRESS.md](docs/PROGRESS.md) |

## Contributing

Read [AGENTS.md](AGENTS.md) before modifying code. Preserve integer-paise contracts, household isolation, synthetic/live separation and explicit user consent. Run backend, frontend and applicable browser tests; document blocked checks. Obtain owner permission before public deployment or provider submission. Never add undocumented provider tool calls or live purchase execution.

## Author and license

**Manu Bharadwaj** — [GitHub](https://github.com/Manu577228)

IntelliCart is released under the [MIT License](LICENSE). Provider brands and official graphics remain subject to their respective terms. Inter and Manrope are bundled with their [font licenses](frontend/public/fonts/). Built-in generated photographs and prompts are documented in [image assets](docs/evidence/IMAGE_ASSETS.md). [HydroGrid](https://github.com/Manu577228/HydroGrid) informed the architecture, review and evidence structure.

**IntelliCart — Plan smarter. Shop better. Live effortlessly.**

---

[Explore my other engineering projects and algorithm repositories](https://github.com/Manu577228?tab=repositories)
