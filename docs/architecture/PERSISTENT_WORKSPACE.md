# Persistent household workspace

```mermaid
flowchart LR
    B["Signed-in browser"] -->|"Session cookie, CSRF header and active household ID"| G["Server membership and role checks"]
    B -->|"Independent synthetic workspace"| D["Demo session state"]
    G --> W["Persistent household service"]
    W -->|"Household locks for writes"| DB[("PostgreSQL and Flyway")]
    W --> P["Deterministic planning, budgeting and approval"]
    G --> A["Assistant intent policy"]
    A -->|"User-selected message only"| O["Optional Responses API"]
    A --> P
    B -->|"Separate consent"| M["Read-only Swiggy connector"]
    classDef local fill:#fff1df,stroke:#c3723c,color:#3d2416
    classDef store fill:#e8f2eb,stroke:#638a70,color:#203b2d
    classDef external fill:#eff2ff,stroke:#757fb6,color:#292e52
    class B,G,W,P,A,D local
    class DB store
    class O,M external
```

The browser carries a session-bound CSRF token and an expected active household ID. The backend rechecks current membership and treats the ID as a stale-tab guard. It transports a request using the membership captured for that request. Private responses use `Cache-Control: no-store`.

Pantry lots, movement rows, budget rows, saved plans, shopping lists, approval records, group bills and spending records keep relational ownership. A saved plan and a cart preserve immutable JSON snapshots for reproducible review. Composite foreign keys protect same-household relationships. Write transactions lock the household row before changing stock, plans, and quote state. The simulated confirmation stores its operation key and receipt atomically. Owners and managers may approve a quote and the approving account confirms it. A pantry or plan change invalidates the current approval.

Session IDs rotate on sign-in and sign-out. Email verification and password reset consume purpose-bound token digests. A password reset advances the database session version and revokes access through older sessions. Password hash computation is server-side. Invitations are limited to a particular email, stored by digest, assigned an expiry and redeemed once inside a transaction. Local account email ownership has no independent verification. Disposable sessions expire independently of database state.

Assistant history has a 30-day retention window and a 50-exchange per-user per-household cap. It requires opt-in for each exchange. The assistant can parse a model classification via local Ollama or an authorized OpenAI request. The deterministic planner restores recognized explicit constraints even if the classifier omits them. Tools, provider inventory and purchases are outside its authority. Model plans are previews.

Recorded spending comes from an explicit household log. A simulated purchase increases the simulation count, while real recorded spend uses only household-entered amounts. [Threat model](../security/THREAT_MODEL.md) · [Private workspace setup](../deployment/PRIVATE_WORKSPACE.md).
