# Swiggy Builders Club submission checklist

Provider contract and release material reviewed on 1 December 2026. The local build includes PostgreSQL-backed accounts and shared households, an isolated synthetic demo, and an opt-in read-only Swiggy connector. Public OAuth metadata and four-server tool references were verified. Instamart address lookup, product search and cart inspection succeeded after the account owner connected. Publication and Swiggy production approval are pending. [Redacted live read evidence](../evidence/SWIGGY_LIVE_READ.md).

## Public process

| Check | Verified requirement |
| --- | --- |
| Developer showcase | Present a concrete use case and demonstrate the complete workflow. Swiggy describes a working video, deployed application, or GitHub repository with setup instructions as ways to show the work. IntelliCart’s submission package targets all three, subject to Manu’s publication approval. [Developer track](https://mcp.swiggy.com/builders/developers/) |
| Individual application | The live form requires applicant name and email, application category, project name, GitHub or portfolio URL, LinkedIn, use case, selected MCP servers, technical architecture, exact production callback URI, a working demo video link, and acknowledgment of MCP terms. Integration type and expected request volume are optional form fields. [Individual developer application](https://forms.gle/4vkeKyqm15Qb6fnJA) |
| Links and redirect URI | The individual application requires a video reviewers can view without requesting access. Enter only the real production callback URI in the form. Keep the localhost callback for development. [Individual developer application](https://forms.gle/4vkeKyqm15Qb6fnJA) · [Developer quickstart](https://mcp.swiggy.com/builders/docs/start/developer/) |
| Legal fields | The individual form also requests legal name, date of birth, PAN, address, business category, email for the agreement, and confirmation of authorization. Its legal section says Swiggy will send an agreement for e-signature and roll out access after it receives the signed agreement. The account owner handles these fields directly in the official form. [Individual developer application](https://forms.gle/4vkeKyqm15Qb6fnJA) |
| Production review | Prepare exact HTTPS callback URIs, egress IP or gateway details, a security contact, data handling declaration, deployment environment and terms acknowledgment. The general checklist lists a security audit summary, certification and traffic plan as optional evidence. The individual form inspected on 30 November offered Food, Instamart and Dineout selections. IntelliCart implements read-only workflows for all four documented servers. Confirm the correct application path and attribution for Scenes with Swiggy before submission. [Production access](https://mcp.swiggy.com/builders/access/) · [Individual developer application](https://forms.gle/4vkeKyqm15Qb6fnJA) |
| Staging and release | The onboarding guide describes staged access followed by production review. The launch checklist asks for at least 48 hours of green staging, confirmed production access, redirect allowlisting, retry and rate-limit handling, user-visible checkout confirmation where applicable, operational and privacy readiness, and gradual rollout. [Access and onboarding](https://mcp.swiggy.com/builders/docs/operate/access/) · [Go-live checklist](https://mcp.swiggy.com/builders/docs/build/ship-to-production/) |

No dated cohort deadline or separate cohort checklist was identified in these public sources. Follow the official access page to the current form immediately before submission.

## Submission artifacts

| Artifact | Status | Evidence or dependency |
| --- | --- | --- |
| Reproducible application | Available locally | [Install and run](../../README.md) and [deployment guide](../deployment/DEPLOYMENT.md). Use the runnable PostgreSQL workspace or isolated synthetic demo from the same build. Verify a fresh setup before sharing. |
| Working prototype URL | Pending publication approval | Owner approval and verified synthetic deployment are required before listing a public URL. |
| Public GitHub repository | Pending publication approval | Local repository is prepared. Owner chooses the GitHub namespace and authorizes publication. Use the resulting URL in the application when available. |
| Product demonstration storyboard and recording | Storyboard ready, recording pending | [Storyboard](STORYBOARD.md). Capture and review a playable clip. Use synthetic data for checkout and record read-only Swiggy evidence only after the account owner verifies it. |
| Project overview and problem/solution description | Prepared locally | [Project overview PDF](IntelliCart-Project-Overview.pdf) and [product and feature reference](../../README.md). |
| Architecture overview | Ready for review | [Architecture](../architecture/SYSTEM.md), [diagrams](../architecture/diagrams/), and [design decisions](../architecture/ADRS.md). |
| Verified Swiggy MCP evidence | Instamart reads verified with the account owner. Contracts for all four servers verified with fixtures. | [Redacted live read evidence](../evidence/SWIGGY_LIVE_READ.md) · [Provider research](../research/SWIGGY_MCP_CAPABILITIES.md). |
| Security and privacy declaration | Drafted | [Threat model](../security/THREAT_MODEL.md) and [privacy section of application draft](PRODUCTION_ACCESS_DRAFT.md). Final declaration depends on approved infrastructure and data flows. |
| Testing and benchmark evidence | Verified locally | [Verification results](../testing/LOCAL_COMPLETION_VERIFICATION.md) · [Benchmark reproduction](../../benchmarks/README.md). |
| Production access application | Draft only | [Application draft](PRODUCTION_ACCESS_DRAFT.md). Contact links, production redirect, launch environment, reviewed video, legal details, declarations and signed terms need owner action. |
| Known limitations and reproduction | Ready for review | [Product status and reproduction](../../README.md), [security release gates](../security/THREAT_MODEL.md), and [adapter limitations](../research/SWIGGY_MCP_CAPABILITIES.md). |

## Reproduce a read-only account-authorized result

1. Use the native setup in a private browser session. Keep screen recording and DevTools closed until consent and address selection finish. From the IntelliCart repository root, start these programs in separate terminals.

   **API**

   ```sh
   mvn -f backend/pom.xml -DskipTests package
   INTELLICART_MCP_ENABLED=true INTELLICART_MCP_LOCAL_ORIGIN=http://localhost:5173 \
     java -jar backend/target/intellicart-api-0.1.0-SNAPSHOT.jar --server.address=127.0.0.1
   ```

   **Frontend**

   ```sh
   npm --prefix frontend ci
   npm --prefix frontend run dev -- --host localhost --port 5173 --strictPort
   ```

2. Open [IntelliCart Integrations](http://localhost:5173/app/integration). Select **Connect to Swiggy**. Check that the browser is on `https://mcp.swiggy.com` before entering a phone number or OTP. The browser returns to `http://localhost:5173/api/integrations/swiggy/callback` and then the Integration screen. Verify the connection shows **Connected · Read-only**.
3. Choose a service, then select **Show tools** to verify that its expected read names appear. Food and Instamart support delivery search and current cart inspection. Dineout supports restaurant search, details and availability. Scenes supports event discovery and filtering, details and show schedules.
4. Perform one explicit read under the selected service. For Food or Instamart, load saved addresses, select one, and search a neutral term such as “biryani” or “rice”. For Dineout, choose a city, search by cuisine, open a restaurant and read availability. For Scenes, choose a city, open a returned event and check venue-specific show times. Verify the source and attribution. A valid zero-result response proves connectivity. Keep cart contents out of recordings unless the account owner separately approves the exact redacted content.
5. Record the date and time, build revision, server, tool name and normalized outcome. If sharing a screenshot, capture only the connection/tool names and an approved portion of the result card. Crop or redact the selected address, delivery area, restaurant distance, account details, product or order identifiers and any credential material. Keep raw responses, request headers, provider URLs containing OAuth parameters, network exports and recorded OTP screens out of the package.
6. Select **Disconnect Swiggy** and confirm the connection badge clears. Stop the local processes after verification. If registration or consent rejects the callback, record the normalized failure and use the official support channel rather than changing hosts or exchanging credentials.

The localhost owner flow produced three successful Instamart read operations. The other three services have fixture coverage. No purchase, reservation or charge was made. [Redacted live read evidence](../evidence/SWIGGY_LIVE_READ.md) · [Swiggy authentication](https://mcp.swiggy.com/builders/docs/start/authenticate/) · [Brand guidelines](https://mcp.swiggy.com/builders/docs/operate/brand-guidelines/)

## Owner decisions before any public action

1. Approve the repository destination, synthetic demo hosting, video access and the exact assets to publish. The public demo should keep Swiggy access disabled and use synthetic shopping data. Public registration with private household information also requires an account ownership and recovery review.
2. Approve the evidence screenshots and video before upload. Keep date of birth, PAN, legal and saved delivery addresses, phone number, OTP, credentials and private contact details out of source files, commit history, screenshots, PDFs and videos. Use the official application form directly for requested legal details.
3. Verify the final application details with the chosen production infrastructure and exact HTTPS callback. Review the applicable terms with Swiggy, submit the approved package when ready, and complete any agreement, staging and allowlisting required for live access. Describe prototype and provider access status accurately. Complete separate owner and provider release approval before enabling any real checkout, payment or reservation workflow. [Checkout runbook](../deployment/SWIGGY_CHECKOUT.md).
