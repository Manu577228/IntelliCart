# Run the private household workspace

Start the storefront, API and PostgreSQL together.

```sh
docker compose up --build --wait
```

Open [IntelliCart](http://localhost:5173), select **Sign in or create an account**, register, complete email verification, and create a household. The local Compose Mailpit inbox is at [localhost:8025](http://localhost:8025). Open the captured verification message and confirm the email address. The **Forgot password?** entry point sends a one-time reset link to the same inbox. [Account email controls](../security/ACCOUNT_EMAIL.md). The starter catalog and quotes are simulated. Signed-in households can use **Integrations → Checkout rehearsal** to practise versioned Food or Instamart quote review and recovery with fictional data. Pantry quantities, plans, shared groups and user-entered spending are stored in PostgreSQL. Use **Settings** to switch households, copy an invitation or export account and household data. Send invitation links directly to their intended recipients. A recipient signs in with the matching email and accepts the invitation.

The demo at [localhost:5173/app](http://localhost:5173/app) stays isolated. The signed-in workspace starts at [localhost:5173/home](http://localhost:5173/home).

## Optional model-based assistant

The assistant works with local rules by default. For local inference, enable the Ollama override and download the pinned model into its isolated Docker volume. The application does not publish the local model server's port.

```sh
docker compose -f compose.yaml -f infrastructure/compose.ollama.yaml up -d --wait ollama
docker compose -f compose.yaml -f infrastructure/compose.ollama.yaml exec ollama ollama pull qwen2.5:1.5b
docker compose -f compose.yaml -f infrastructure/compose.ollama.yaml up --build --wait
```

The checkbox in **AI Assistant** identifies the selected provider. Ollama runs the configured model locally, with cloud features disabled. [Ollama structured outputs](https://docs.ollama.com/capabilities/structured-outputs) · [Ollama local settings](https://docs.ollama.com/faq).

### OpenAI option

To enable model-based intent extraction, provision an OpenAI API key in a private environment or the project’s ignored `.env` and set `INTELLICART_OPENAI_MODEL` to a Responses API model your project can use with Structured Outputs. Recreate the API service after adding both settings.

```sh
docker compose up --build --wait api
```

Confirm the model toggle appears under **AI Assistant** in a signed-in household. Selecting it for a message sends that message to the configured provider and requests a structured intent. IntelliCart supplies no account, pantry, budget history or Swiggy fields to the provider. The backend checks the returned fields, applies recognized explicit limits and dietary exclusions, and creates a meal preview using its own planner. Purchase requests can only route to cart review. Provider errors fall back to the rules path. Saved exchanges are optional, private to their author within a household, and clearable. The Responses request sets `store: false` and provider policies still apply. [OpenAI quickstart](https://developers.openai.com/api/docs/quickstart) · [Structured Outputs](https://developers.openai.com/api/docs/guides/structured-outputs).

## Account-authorized Swiggy validation

The standard Compose stack disables Swiggy access. For authenticated local discovery with a private workspace, run the database container and launch the apps natively. This optional Compose override adds loopback database and SMTP ports. The following commands assume the default local Compose database credentials from `.env.example`.

```sh
docker compose -f compose.yaml -f infrastructure/compose.local-integrations.yaml up -d --wait postgres mailpit
mvn -f backend/pom.xml -DskipTests package
SPRING_PROFILES_ACTIVE=postgres JDBC_DATABASE_URL=jdbc:postgresql://127.0.0.1:55432/intellicart \
  JDBC_DATABASE_USER=intellicart JDBC_DATABASE_PASSWORD=local-demo-only \
  INTELLICART_MCP_ENABLED=true INTELLICART_MCP_LOCAL_ORIGIN=http://localhost:5173 \
  INTELLICART_EMAIL_ENABLED=true INTELLICART_REQUIRE_VERIFIED_EMAIL=true \
  INTELLICART_SMTP_HOST=127.0.0.1 INTELLICART_SMTP_PORT=51025 \
  INTELLICART_SMTP_FROM=no-reply@intellicart.test INTELLICART_EMAIL_PUBLIC_ORIGIN=http://localhost:5173 \
  java -jar backend/target/intellicart-api-0.1.0-SNAPSHOT.jar --server.address=127.0.0.1
```

In a second terminal run `npm --prefix frontend ci` and `npm --prefix frontend run dev`. Open the exact origin `http://localhost:5173`. If a previous Compose frontend is using that port, stop that frontend or use a different exact localhost origin for both Vite and the MCP configuration. Follow the [account-owner read-only walkthrough](../research/SWIGGY_MCP_CAPABILITIES.md#local-authenticated-verification). [Checkout release gates](SWIGGY_CHECKOUT.md).

## Hosting boundary

The current account flow is suitable for local or controlled testing. Public rollout requires production SMTP delivery, TLS proxy checks, secret provisioning, account deletion and retention policies, multi-instance sessions, monitoring, a supported Spring release, and provider approvals. A deployment containing only the synthetic demo can use the earlier [deployment runbook](DEPLOYMENT.md). Public publishing and provider application submission are separate approvals.
