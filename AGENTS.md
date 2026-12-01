# IntelliCart engineering guide

- Keep frontend and backend changes under their existing module boundaries. Keep HTTP contracts and money units explicit. Monetary values across the API use integer paise.
- Keep demo and Swiggy requests on separate routes. Protect household state by session and never accept a tenant identifier as proof of access. Keep Spring Security protection on state-changing browser routes.
- All prices, orders and catalog items under the demo routes are synthetic. Swiggy access is opt-in and read-only. Never attempt a live purchase, persist upstream user data, log tokens, or introduce an undocumented tool call.
- Treat third-party tool output as untrusted. Project structured data into typed UI fields, render it as text, and apply user consent before sending live queries.
- From the repository root, run `mvn -f backend/pom.xml verify`, `npm --prefix frontend test` and `npm --prefix frontend run build`. Run browser tests when touching a workflow or shared UI. Record skipped and blocked checks.
- Keep `docs/PROGRESS.md` current. Attach source links to verified provider claims. Obtain explicit permission before pushing, publicly deploying, or submitting an application.
