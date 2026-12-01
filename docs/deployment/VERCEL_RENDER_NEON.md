# IntelliCart hosting — Vercel, Render, Neon

## Release boundary

This guide prepares a **synthetic preview**. The app has local PostgreSQL household workflows and read-only Swiggy MCP support, but production account security and provider authorization have not been verified. **Do not enable Swiggy MCP or live checkout on a public deployment.** All demo inventory, prices, restaurant data, and receipts are synthetic.

## Render backend

1. Create a Docker web service from this repository using the repository root as Docker context and `infrastructure/api.Dockerfile` as Dockerfile.
2. Configure health check `/actuator/health`. The app reads Render's `PORT`.
3. For a safe public synthetic preview, set these environment variables:
   - `SPRING_PROFILES_ACTIVE=demo`
   - `SESSION_SECURE=true`
   - `INTELLICART_MCP_ENABLED=false`
4. Deploy a single instance. Demo sessions are held in process memory and can reset on restart.
5. Save the actual HTTPS Render hostname. Verify `https://YOUR_RENDER_HOST.onrender.com/actuator/health` returns `{"status":"UP"}`.

## Vercel frontend

1. Import the repository with **Root Directory** `frontend`, **Framework Preset** Vite, **Build Command** `npm run build`, and **Output Directory** `dist`.
2. Replace `REPLACE_WITH_RENDER_HOST` everywhere in `frontend/vercel.json` with the actual Render hostname, with no scheme or path.
3. Deploy the updated branch or merge its reviewed configuration. **Do not deploy the placeholder**; API calls will fail until it is replaced.
4. The config routes `/api/*` and `/openapi.json` to Render and uses the SPA fallback for client pages. Confirm reloads on `/app` and other nested routes.
5. Use HTTPS and same-origin browser requests. Verify session cookies, CSRF mutation protection and no-store responses in an actual browser before publishing.

## Neon — reserved for controlled staging

For PostgreSQL-backed testing, provision a Neon database and configure these **Render secrets** rather than committing credentials:

- `SPRING_PROFILES_ACTIVE=postgres`
- `JDBC_DATABASE_URL=jdbc:postgresql://HOST/DB?sslmode=verify-full` (adapt using Neon's actual JDBC endpoint and trust configuration)
- `JDBC_DATABASE_USER`
- `JDBC_DATABASE_PASSWORD`
- `SESSION_SECURE=true`

Flyway migrations run on startup. A database alone is insufficient for a safe public multiuser launch: the app uses in-memory HTTP sessions and still requires production SMTP configuration, abuse controls, secure reverse-proxy validation, account deletion/retention policies, monitoring, backups and staged tests. Do not expose publicly registered accounts before those gates are satisfied.

## Production Swiggy OAuth

The existing connector intentionally accepts only loopback requests, with local callback:
`http://localhost:5173/api/integrations/swiggy/callback`

**There is no valid hosted callback yet.** Registering a hypothetical HTTPS callback in the Swiggy form does not enable this code path. A production launch needs explicit Swiggy approval, an allowed redirect, secure stateful token/session handling, and deployment-time verification; live placement is separately prohibited until quote-binding protections and provider-approved contract requirements are met.

## Acceptance checklist

- [ ] Render responds `UP` on `/actuator/health`
- [ ] Vercel serves both root and nested SPA routes
- [ ] Vercel forwards API calls to Render correctly
- [ ] Synthetic dashboard, planning, cart review and reset work
- [ ] CSRF, cookie and two-browser session isolation verified over HTTPS
- [ ] Swiggy MCP disabled and any live checkout unavailable on public preview
- [ ] Browser and service-worker caching do not expose API or account data
- [ ] Secrets and real user/provider data absent from repository, video and logs
- [ ] Rollback revision and smoke-test results recorded

Run `bash docs/deployment/hosted-smoke.sh https://YOUR_APP.vercel.app https://YOUR_API.onrender.com` after both deployments. The script is read-only; manual browser checks remain mandatory.
