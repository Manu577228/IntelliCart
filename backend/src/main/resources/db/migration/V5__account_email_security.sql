ALTER TABLE app_users
    ADD COLUMN email_verified_at timestamptz,
    ADD COLUMN session_version bigint NOT NULL DEFAULT 0 CHECK (session_version >= 0);

CREATE TABLE account_email_tokens (
    token_digest char(64) PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    purpose varchar(24) NOT NULL CHECK (purpose IN ('VERIFY_EMAIL', 'RESET_PASSWORD')),
    issued_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL CHECK (expires_at > issued_at),
    consumed_at timestamptz,
    revoked_at timestamptz,
    CHECK (consumed_at IS NULL OR revoked_at IS NULL)
);

CREATE INDEX account_email_tokens_by_user_purpose
    ON account_email_tokens (user_id, purpose, issued_at DESC);
CREATE INDEX account_email_tokens_expiration ON account_email_tokens (expires_at);
