CREATE TABLE swiggy_checkout_rehearsals (
    id uuid PRIMARY KEY,
    household_id uuid NOT NULL,
    user_id uuid NOT NULL,
    version uuid NOT NULL,
    provider varchar(16) NOT NULL CHECK (provider IN ('food', 'instamart')),
    scenario varchar(32) NOT NULL CHECK (scenario IN ('SUCCESS', 'PRICE_CHANGED', 'ADDRESS_CHANGED',
        'PARTIAL', 'TIMEOUT_RECOVERABLE', 'TIMEOUT_UNKNOWN', 'CASH_UNAVAILABLE')),
    snapshot jsonb NOT NULL,
    fingerprint char(64) NOT NULL,
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL CHECK (expires_at > created_at),
    state varchar(20) NOT NULL CHECK (state IN ('OPEN', 'SUBMITTING', 'CONFIRMED',
        'PARTIAL', 'UNKNOWN', 'REVIEW_REQUIRED', 'FAILED')),
    idempotency_key uuid,
    submitted_at timestamptz,
    outcome jsonb,
    FOREIGN KEY (household_id, user_id) REFERENCES household_members(household_id, user_id) ON DELETE CASCADE,
    UNIQUE (household_id, user_id, idempotency_key),
    CHECK ((state = 'OPEN' AND idempotency_key IS NULL AND submitted_at IS NULL AND outcome IS NULL)
        OR (state = 'SUBMITTING' AND idempotency_key IS NOT NULL AND submitted_at IS NOT NULL AND outcome IS NULL)
        OR (state NOT IN ('OPEN', 'SUBMITTING') AND idempotency_key IS NOT NULL AND submitted_at IS NOT NULL
            AND outcome IS NOT NULL))
);

CREATE INDEX swiggy_checkout_rehearsals_recent ON swiggy_checkout_rehearsals (household_id, user_id, created_at DESC);

-- This is the fake provider's independent write, used to model a lost response.
CREATE TABLE swiggy_checkout_fixture_receipts (
    rehearsal_id uuid PRIMARY KEY REFERENCES swiggy_checkout_rehearsals(id) ON DELETE CASCADE,
    payload jsonb NOT NULL
);
