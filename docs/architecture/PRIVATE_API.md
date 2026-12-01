# Private workspace HTTP API

The OpenAPI document at `/openapi.json` describes the account and persistent workspace request and response shapes. The browser sends a same-origin session cookie. Fetch `GET /api/account/session` to seed the CSRF token, then echo the readable `XSRF-TOKEN` cookie in `X-XSRF-TOKEN` on every POST. Sign-in, registration and sign-out rotate the session and CSRF token.

## Account and household

| Routes | Purpose |
| --- | --- |
| `/api/account/session`, `/register`, `/login`, `/logout` | Status and identity lifecycle. Account routes other than status and session lifecycle require sign-in. |
| `/api/account/preferences`, `/export` | Personal planning preferences and export. |
| `/api/account/email-verification/request`, `/email-verification/complete` | Request or consume a one-time verification token. |
| `/api/account/password-recovery/request`, `/password-recovery/complete` | Generic reset request and one-time reset. |
| `/api/households` | List memberships or create a household. |
| `/api/households/{id}/activate`, `/members` | Switch active context and read visible members. |
| `/api/households/{id}/invitations`, `/api/households/invitations/accept` | Issue and redeem an email-matched, one-time invitation. |
| `/api/households/{id}/groups` | Create and read groups, save settlements and share meal preferences within the group. |

## Household data

All requests below are relative to `/api/household` and require `X-IntelliCart-Household` with the expected household UUID. The backend checks live membership even when the header matches. Inactive contexts return HTTP 409. Members can manage pantry, plans and group activities. Owners and managers approve and cancel simulated quotes. Confirmation requires the approving account and an operation key.

| Routes | Purpose |
| --- | --- |
| `/dashboard`, `/pantry`, `/pantry/{id}/adjust`, `/forecast`, `/notifications` | Household summary, stock and replenishment. |
| `/plan`, `/optimize`, `/catalog`, `/restaurants` | Persisted plan, normalized pack selection and clearly designated synthetic catalog. |
| `/cart`, `/cart/review`, `/cart/approve`, `/cart/simulate`, `/cart/cancel` | Durable simulation quote with locked versions, expiry and idempotent receipt. |
| `/spending`, `/analytics`, `/session/export` | Household-entered spending, activity summary and export. The export includes up to 1,000 recent spending rows. |
| `/assistant`, `/assistant/stream`, `/assistant/status`, `/assistant/history`, `/assistant/history/clear` | Optional model consent, typed result, streamed status and private saved exchanges. |

The SSE endpoint emits a status event and a final typed reply. The response indicates model or rules mode. The model may propose a preview containing validated plan inputs. The normal meal-plan route persists that preview when the user chooses to save it.

Swiggy reads use a separate OAuth session. See [tool contracts and verification](../research/SWIGGY_MCP_CAPABILITIES.md).

The signed-in checkout rehearsal is under `/api/integrations/swiggy/checkout`. It requires the active household header and uses only fixtures. [Checkout and recovery runbook](../deployment/SWIGGY_CHECKOUT.md).
