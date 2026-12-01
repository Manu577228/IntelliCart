# Account email and password recovery

## Local verification

Docker Compose enables the verified-email policy for persistent household accounts and captures SMTP in Mailpit. Open the app at `http://localhost:5173` and the mail tray at `http://localhost:8025`. Use `INTELLICART_PORT` or `INTELLICART_MAIL_PORT` if you set an override. Mailpit's web port is bound to loopback and its SMTP port is internal to the Compose network. Use test mailboxes such as an address under `.test`. [Mailpit SMTP documentation](https://mailpit.axllent.org/docs/usage/sending-messages/).

1. Create an account. IntelliCart sends an ownership verification link and opens a limited session. Household data and personal export become available after mailbox verification.
2. Open the verification message in Mailpit and follow its link. The browser sends the token to IntelliCart in a same-origin, CSRF-protected POST. The URL fragment stays out of HTTP requests for the page.
3. Choose **Forgot password** from sign-in. Follow the recovery message, choose a new password, and sign in again. Previously signed-in browsers must also sign in with the new password.

Existing accounts migrated from before email verification keep their data and start with a pending email address. They can sign in and request a verification link. The native PostgreSQL profile leaves SMTP and mandatory verification disabled by default for offline development. Compose exercises the verified flow by default.

## Security behavior

- Verification and recovery links carry 32 bytes of random entropy. IntelliCart stores the SHA-256 digest, account identifier, purpose, and lifecycle timestamps. It keeps raw tokens out of responses and application logs. The local Mailpit inbox holds the email contents, including the link, for testing.
- Verification expires after 24 hours and recovery after 30 minutes. Issuance locks the account row and revokes earlier unused links of the same purpose. Completion atomically consumes the link and updates only its account. Callers signed in to a different account must sign out before completing a link.
- Valid password recovery requests return the same 202 body. Account lookup and SMTP delivery run in a bounded background queue. Per-mailbox and process-wide requests are limited, with a one-minute issuance cooldown for active links. SMTP failures produce a redacted diagnostic and allow a fresh request.
- Passwords use PBKDF2-HMAC-SHA256 with an individual salt and 600,000 iterations. Reset increments the account session version and revokes outstanding links. Every protected account or household request checks its version. Local Swiggy rejects attached unverified and revoked account sessions and discards their in-memory connection.
- Account status, invitation and recovery responses use private no-store caching. The server generates links from the configured application origin. A configuration that requires verified email must enable SMTP. [OWASP password recovery guidance](https://cheatsheetseries.owasp.org/cheatsheets/Forgot_Password_Cheat_Sheet.html).

## Configuration

| Variable | Default outside Compose |
| --- | --- |
| `INTELLICART_EMAIL_ENABLED` | `false` |
| `INTELLICART_REQUIRE_VERIFIED_EMAIL` | `false` |
| `INTELLICART_EMAIL_PUBLIC_ORIGIN` | `http://localhost:5173` |
| `INTELLICART_SMTP_HOST` | `mailpit` |
| `INTELLICART_SMTP_PORT` | `1025` |
| `INTELLICART_SMTP_FROM` | `no-reply@intellicart.test` |
| `INTELLICART_SMTP_STARTTLS` | `false`, restricted to unauthenticated local development SMTP |
| `INTELLICART_SMTP_USERNAME` and `INTELLICART_SMTP_PASSWORD` | Unset |

Use a trusted HTTPS origin and required STARTTLS for authenticated or remote SMTP. Configure credentials via runtime secrets. Keep the Mailpit inbox private to local testers. SMTP delivery and browser recovery are verified with isolated test mailboxes.
