# IntelliCart — Swiggy Builders Club application packet (1 December 2026)

> Draft for owner review; not submitted. Do not describe hosted OAuth, production Swiggy access, account emails, or Flyway migrations as verified until the checks below pass.

## Ready-to-paste project answers

**Project:** IntelliCart

**Applicant / developer:** Manu Bharadwaj

**Repository:** https://github.com/Manu577228/IntelliCart

**Working synthetic demo:** https://intellicart-rho.vercel.app

**Project category:** AI-assisted household shopping, meal planning and read-only commerce discovery

**What it does:** IntelliCart helps households plan meals from pantry stock, generate shopping lists within budgets, keep shared household data and settle group expenses. Its isolated public demo uses synthetic catalog, pricing and checkout data. The opt-in Swiggy adapter is built to discover Food/Instamart offers and inspect existing carts, explore Dineout restaurants/availability, and browse Scenes events, subject to provider scope and user authorization.

**Integration requested:** Read-only access to Food, Instamart and Dineout; ask Swiggy whether Scenes is available to this application track. Do not request order-placement or payment permissions as part of the initial rollout.

**Technical architecture:** React/Vite frontend on Vercel; Java 21/Spring Boot REST API on Render; Neon PostgreSQL for persistent household accounts and data using Flyway versioned migrations. Browser API traffic is same-origin through Vercel rewrites. The existing public Render service runs the synthetic `demo` profile; the database-backed profile is **not yet deployed and verified**.

**Proposed hosted callback (not yet approved by Swiggy):** `https://intellicart-rho.vercel.app/api/integrations/swiggy/callback`

**Local development callback:** `http://localhost:5173/api/integrations/swiggy/callback`

**Data handling:** The provider integration requires explicit OAuth consent; credentials are exchanged server-side with PKCE, stored in server session memory, not recorded in household PostgreSQL tables or synthetic demo fixtures. The adapter allowlists read-only tools; real checkout remains disabled. Hosted consent requires verified IntelliCart accounts and confirmed Swiggy redirect authorization.

**Demo evidence:** Public synthetic prototype and source repository. Add a reviewer-accessible video URL only after recording and checking it. The recorded local Instamart read evidence is not hosted-production validation.

**Security:** HTTPS public origin, Spring Security/CSRF, HTTP-only session cookie, short-lived email action tokens (digest at rest), throttling and scoped household authorization. Production rollout still requires HTTPS session/cookie verification, signup/reset email confirmation and operational monitoring.

**Estimated request volume:** To be supplied by the applicant; do not invent traffic estimates.

**Contact, LinkedIn, video, legal details:** Applicant must provide verified details directly in the form. Do not commit PAN, date of birth, residential address, phone, email credentials or OAuth tokens.

## Verification and release gates

| Gate | Evidence as of 2026-12-01 | Required next action |
| --- | --- | --- |
| GitHub CI for main | Successful on commit `6b801e4443c0bfd9fc2c55a6057a538c9c66a4ec` ([run](https://github.com/Manu577228/IntelliCart/actions/runs/46635804407)) | Re-run for any new code revision |
| Vercel production | Deployment reported `READY`, using the above commit | Confirm GET root, SPA route, same-origin backend proxy and isolated demo browser flow |
| Render public API | `intellicart-api` reported live with Spring `demo` profile | Keep unchanged pending release checks |
| Neon PostgreSQL | IntelliCart project `fragrant-mountain-37118624`, default branch named `staging`; public schema currently has no application tables or Flyway history | Run migrations **through Flyway** against isolated database-backed Render staging service, verify version/checksum/success rows |
| Resend | Opt-in HTTPS sender code merged | On staging only, use existing securely stored key, `INTELLICART_EMAIL_PROVIDER=resend`, `INTELLICART_SMTP_FROM=onboarding@resend.dev`, `INTELLICART_EMAIL_PUBLIC_ORIGIN` set to a tested HTTPS site; test to an eligible account-owned mailbox. Resend's sandbox sender must not be advertised as universal public delivery |
| Registration / verification / password recovery | Verified in local tests, not hosted production | Create test account; inspect real mail; verify one-time links, expiration, rate limits, session revocation and CSRF |
| Hosted Swiggy OAuth | Code accepts only the exact Vercel HTTPS origin or localhost; no verified hosted consent or redirect allowlisting | Request Swiggy approval; use test account, verify state/PKCE, callback, session continuity, consent cancellation and disconnect |
| Public rollout | Synthetic demo currently served | Do not switch demo to postgres or enable hosted Swiggy until staging and rollback are proven |

## Recommended isolated environment

Use a separate **Render free-plan** staging service, manually deployed from a non-main GitHub branch with auto-deploy disabled. Do not change the existing `intellicart-api` service or `frontend/vercel.json` during validation. Never commit a Neon password or Resend key. Use the Render dashboard's existing workspace and an isolated Neon database branch if quota permits.

Backend configuration for PostgreSQL: `SPRING_PROFILES_ACTIVE=postgres`, `JDBC_DATABASE_URL`, `JDBC_DATABASE_USER`, `JDBC_DATABASE_PASSWORD`, `SESSION_SECURE=true`, `INTELLICART_MCP_ENABLED=false`. Start with `INTELLICART_EMAIL_ENABLED=false` until backend health and Flyway pass, then activate provider/verified-email settings in staging only. After `flyway_schema_history` shows V1–V6 with `success=true`, verify real routes and emails. Keep test accounts and provider consents private.

**Release decision:** No production promotion or Swiggy application submission is authorized by this draft. This document is an application preparation artifact, not provider approval.
