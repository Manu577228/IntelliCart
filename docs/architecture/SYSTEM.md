# Architecture

See [persistent workspace architecture](PERSISTENT_WORKSPACE.md) for signed-in behavior and database ownership.

The default runtime is an isolated household demo with a same-origin browser and Java API. The optional localhost gateway is a separate read-only route family. Only the gateway connects to Swiggy. PostgreSQL and Flyway validate the durable schema under the postgres profile. Demo mutations live in a browser-owned server session and disappear on reset or expiry.

## System context, containers and trust boundaries

```mermaid
flowchart LR
    U["Household member"] --> W["React PWA · browser"]
    W -->|"same-origin JSON and cookies"| P["Vite proxy or Nginx"]
    P --> A["Spring Boot modular monolith"]
    A --> D["Synthetic session state"]
    A -->|"postgres profile · Flyway"| DB[("PostgreSQL")]
    U -->|"separate Swiggy login and consent"| S["Swiggy OAuth"]
    A -->|"read-only tools after consent"| M["Swiggy MCP · Food and Instamart"]
    classDef human fill:#fff1df,stroke:#d66b28,color:#3b2316
    classDef ic fill:#ebf3ff,stroke:#5376b2,color:#192c4a
    classDef external fill:#fdf0f6,stroke:#a35e89,color:#461e36
    class U human
    class W,P,A,D,DB ic
    class S,M external
```

## Frontend and backend components

```mermaid
flowchart TB
    subgraph browser["Frontend"]
      Route["React Router and accessible views"] --> Query["TanStack Query and typed HTTP client"]
      Worker["Service worker · static shell"] --> Route
    end
    subgraph backend["Backend"]
      Security["Spring Security and browser session boundary"] --> Demo["Demo API"]
      Security --> Gateway["Optional MCP API"]
      Demo --> Pantry["Pantry, consumption, notifications"]
      Demo --> Planner["Recipe fixtures and meal planner"]
      Demo --> Checkout["Commerce approval and activity"]
      Demo --> Group["Expense shares and settlement"]
      Planner --> Packs["Pack cost optimizer"]
      Checkout --> Packs
      Gateway --> OAuth["OAuth state, PKCE, token lifecycle"]
      Gateway --> Tools["Tool visibility, validation and projection"]
    end
    Query --> Security
    classDef indigo fill:#eceffd,stroke:#686bbe,color:#202148
    classDef orange fill:#fff0e2,stroke:#ce682d,color:#3e2618
    classDef green fill:#eaf4e8,stroke:#528369,color:#1e3c2b
    class Route,Query,Worker indigo
    class Pantry,Planner,Checkout,Packs,Group orange
    class Security,Gateway,OAuth,Tools green
```

## Database relationships

```mermaid
erDiagram
    USER_ACCOUNT ||--o{ HOUSEHOLD_MEMBER : belongs_via
    HOUSEHOLD ||--o{ HOUSEHOLD_MEMBER : includes
    USER_ACCOUNT ||--o{ USER_PREFERENCE : configures
    HOUSEHOLD ||--o{ PANTRY_ITEM : stores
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
    HOUSEHOLD ||--o{ NOTIFICATION : receives
    HOUSEHOLD ||--o{ AUDIT_EVENT : scopes
```

This view uses domain names. The migration under `backend/src/main/resources/db/migration/` defines exact SQL identifiers, constraints and indexes. Production account provisioning and durable tenant-scoped CRUD require repository and identity work in addition to these tables.

## MCP authorization, controlled tool execution and errors

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant W as Browser
    participant A as IntelliCart gateway
    participant O as Swiggy OAuth
    participant M as Swiggy MCP
    U->>W: Request connection
    W->>A: Start OAuth with same-origin CSRF header
    A->>O: Discover OAuth and register local redirect
    A-->>W: Authorization URL with state and S256 challenge
    W->>O: User sign-in and consent
    O-->>A: Browser redirect with authorization code
    A->>O: Exchange code using the original verifier
    U->>W: Submit a specific read-only request
    W->>A: Search with user-selected address
    A->>M: Discover tools and issue allowlisted request
    alt Response accepted
        M-->>A: Structured result
        A-->>W: Projected text fields
    else Auth, rate limit, timeout or malformed response
        M-->>A: Error or lost response
        A-->>W: Normalized status with reconnect or retry path
    end
```

The in-product assistant parses supported demo intents using local code. The optional integration requires an explicit action in its own screen. The UI treats remote strings as text.

## Pantry lifecycle, meal planning and pack optimization

```mermaid
flowchart LR
    Add["Record quantity, unit and expiry"] --> Lots["Session pantry"]
    Use["Record consumption"] --> Lots
    Lots -->|"expiry and stock filters"| Notify["Pantry notifications and forecast"]
    Lots --> Planner["Meals under dietary, time and budget constraints"]
    Pref["Days, servings, dietary exclusions and budget"] --> Planner
    Planner --> Net["Subtract measured pantry quantities"]
    Net --> Pack["Choose feasible packs with integer costs"]
    Pack --> Cart["Build a reviewed synthetic quote"]
    classDef pantry fill:#e9f4ea,stroke:#578265,color:#1a3626
    classDef plan fill:#fff1e0,stroke:#c8743d,color:#442817
    class Add,Use,Lots,Notify pantry
    class Pref,Planner,Net,Pack,Cart plan
```

## Cart lifecycle, approval and recovery

```mermaid
stateDiagram-v2
    [*] --> DRAFT
    DRAFT --> PLANNED: select items
    PLANNED --> REVIEW_REQUIRED: quote for review
    REVIEW_REQUIRED --> APPROVED: explicit consent and version match
    REVIEW_REQUIRED --> EXPIRED: quote deadline
    APPROVED --> EXPIRED: quote deadline
    APPROVED --> REVIEW_REQUIRED: new quote invalidates consent
    APPROVED --> EXECUTING: valid approval and operation key
    EXECUTING --> CONFIRMED: one simulated receipt
    EXECUTING --> FAILED: failure reported
    EXECUTING --> UNKNOWN_OUTCOME: unresolved external result
    UNKNOWN_OUTCOME --> CONFIRMED: verified receipt
    UNKNOWN_OUTCOME --> FAILED: verified failure
    REVIEW_REQUIRED --> CANCELLED: cancel
```

The states for uncertain external results describe future live transaction recovery. The simulated executor uses local synchronization and has a definitive outcome. There is no live execution adapter.

## Group expense and settlement

```mermaid
flowchart LR
    Parties["Named demo participants and contribution amounts"] --> Weights["Equal or weighted shares"]
    Bill["Final amount in integer paise"] --> Weights
    Weights --> Remainder["Allocate remainder by fractional rank"]
    Remainder --> Balances["Find each participant's net balance"]
    Balances --> Transfers["Match debtor and creditor balances"]
    Transfers --> Summary["Show a balanced settlement"]
    classDef mint fill:#e8f4ec,stroke:#5e8d73,color:#244032
    classDef apricot fill:#fff1df,stroke:#c6793e,color:#4e2c18
    class Parties,Bill,Weights mint
    class Remainder,Balances,Transfers,Summary apricot
```

## Deployment and CI/CD

```mermaid
flowchart LR
    Repo["Local release or GitHub review"] --> CI["Build and unit checks"]
    CI --> Verify["Browser, database and dependency checks"]
    Verify --> Artifacts["Static assets and API image"]
    Artifacts --> Compose["Local Compose · loopback"]
    Artifacts --> Gate{"Owner approves release"}
    Gate --> Vercel["Potential Vercel static frontend"]
    Vercel -->|"same-origin rewrite"| Render["Potential Render API"]
    Render -->|"TLS JDBC"| Neon[("Potential Neon database")]
    classDef verify fill:#e8f0ff,stroke:#637fbb,color:#21375d
    classDef release fill:#fff0df,stroke:#d17c32,color:#513017
    class Repo,CI,Verify,Artifacts,Compose verify
    class Gate,Vercel,Render,Neon release
```

Swiggy production access is governed by its separate application and allowlisting process. See [deployment and rollback](../deployment/DEPLOYMENT.md) and [the integration research](../research/SWIGGY_MCP_CAPABILITIES.md).
