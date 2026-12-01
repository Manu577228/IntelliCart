# Architecture decision records

## ADR-001 · Modular monolith

**Accepted.** Use one Spring Boot service with a typed React client. Keep domain and integration classes separated by package. Synchronous session scope keeps quote and consent updates atomic in the demo. A scale-out version needs durable per-household transactions and operational demand before adding queues or caches.

## ADR-002 · Session-isolated synthetic mode

**Accepted.** Initialize an independent fixture set per browser session, with CSRF-protected operations and explicit reset. Anonymous trial access avoids credentials and merchant data. Session state trades persistence across restarts for easy teardown. The SQL schema and profile give persistent models a verified migration starting point.

## ADR-003 · Catalog and advice provenance

**Accepted.** Keep demo fixtures and official merchant calls on separate routes and screens. Require opt-in account authorization, restrict live tools to read-only discovery, and project upstream output into the minimum display fields. Persist demo fixtures separately from any prospective live merchant data.

## ADR-004 · Integer arithmetic and quote binding

**Accepted.** API values are integer paise. Bind approval to the exact quote version and deadline. In a single demo process, synchronize execution by session and scope idempotency receipts to that session. Hosted transactional workflows require durable locks, receipts and provider reconciliation.

## ADR-005 · Same-origin browser access

**Accepted.** Proxy API paths from the Vite or Nginx origin. Spring Security issues HTTP-only session cookies and expects a CSRF header on state-changing requests. TLS deployments turn on secure cookies. OAuth redirect state and verifier are session-bound.

## ADR-006 · Bounded local intelligence

**Accepted.** Use a finite recipe catalog, inspectable rules, and explicit optimization constraints. This creates testable results and avoids exposing user prompts to a model provider. A model-backed parser can integrate behind the typed intent boundary after privacy and quality review.

## ADR-007 · Runtime and dependency compatibility

**Accepted for the prototype.** Java 21 LTS, Maven 3.9, Spring Boot 3.5.16 and the Spring-managed BOM make up the backend line tested here. Node 24 LTS, React 19, Vite 7 and TypeScript 5.9 make up the frontend line. PostgreSQL 16 is used in Compose and the migration suite. Spring Boot 3.5.16 is the final OSS 3.5 release. Before public deployment, upgrade to an actively supported Boot line and rerun security, migration and adapter checks. [Spring Boot 3.5.16 release](https://spring.io/blog/2026/06/25/spring-boot-3-5-16-available-now/) · [Node release schedule](https://github.com/nodejs/Release).
