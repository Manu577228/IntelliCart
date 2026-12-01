# Deployment and rollback

## Local application

From the project root:

```sh
docker compose up --build --wait
curl --fail http://127.0.0.1:5173/api/health
```

Open [localhost:5173](http://localhost:5173). Compose exposes only the browser proxy, and binds it to loopback. PostgreSQL starts before the API and the postgres profile runs Flyway before serving. The volume retains the migration database. The IntelliCart API maintains each synthetic demo workspace in its own session and stores signed-in activity in PostgreSQL. [Private workspace setup](PRIVATE_WORKSPACE.md). To stop services and keep the database, run `docker compose down`. A changed local port can be set via `INTELLICART_PORT` in the shell or `.env`.

## Planned hosted synthetic demo

The following configuration describes a potential synthetic release once the owner approves publication. Use the demo profile on a public synthetic deployment. Public account enrollment and live Swiggy access have independent release gates. [Private workspace hosting boundary](PRIVATE_WORKSPACE.md#hosting-boundary).

1. Create a Render Docker web service from the repository root and select `infrastructure/api.Dockerfile`. Use one replica because demo state is process-local. Configure `/actuator/health` for health checks and let the API read Render's `PORT`. Set `SESSION_SECURE=true` and `INTELLICART_MCP_ENABLED=false`.
2. For schema verification in the hosted environment, set `SPRING_PROFILES_ACTIVE=postgres` and supply `JDBC_DATABASE_URL`, `JDBC_DATABASE_USER` and `JDBC_DATABASE_PASSWORD` through Render secrets. Use an SSL-verified PostgreSQL connection with a dedicated database role. Use a separate database for staging. [Render web services](https://render.com/docs/web-services) · [Render health checks](https://render.com/docs/health-checks).
3. Import `frontend/` into Vercel, set the framework preset to Vite and deploy `dist` after `npm run build`. Define an external rewrite from `/api/:path*` to the Render service’s `/api/:path*`, above the SPA fallback. Map `/api/health` to `/actuator/health` before that wildcard if exposing health on the browser origin. Preserve browser cookie traffic and leave API caching disabled. [Vercel rewrites](https://vercel.com/docs/routing/rewrites).
4. In private staging, confirm health, a fresh browser session, versioned approval, two-session isolation and navigation to a nested URL. Exercise cookies over HTTPS, direct-origin unauthorized mutations, service-worker updates and API no-store headers. Validate the same-origin proxy rather than enabling general CORS.
5. Record release revisions, test evidence, data retention and a rollback target. Keep upstream rate, retention, redirects and branding decisions in the separate Swiggy request.

## Rollback

Move Vercel traffic to the last successful frontend revision and restore the matching Render build artifact. Verify health and walk through the demo with fresh browser sessions. Expect volatile demo sessions to reset after an API redeploy. For any persistent release, verify SQL compatibility with the old artifact first and use a tested database recovery plan instead of editing already applied Flyway files. [Render rollbacks](https://render.com/docs/rollbacks).

## Common failures

- **Port occupied.** Choose a different Compose port with `INTELLICART_PORT`. The local OAuth callback must match the specific localhost origin configured for the separate connector.
- **API starts but browser reports network errors.** Check the API's health and ensure the Vite API proxy target or Compose service matches the running backend.
- **HTTP 403 during demo mutation.** Load a GET endpoint in the same origin first and echo its `XSRF-TOKEN` cookie in the `X-XSRF-TOKEN` header. Browser cross-origin callers are unsupported.
- **Database reports auth errors after changing Compose variables.** Existing PostgreSQL volumes retain their original credentials. Point at the correct role and database first. Only delete a disposable local volume after confirming it contains no needed data.
