CREATE TABLE household_invitations (
    token_digest char(64) PRIMARY KEY,
    household_id uuid NOT NULL REFERENCES households(id) ON DELETE CASCADE,
    email varchar(320) NOT NULL CHECK (email = lower(email)),
    created_by uuid NOT NULL,
    created_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL CHECK (expires_at > created_at),
    accepted_at timestamptz,
    accepted_by uuid,
    revoked_at timestamptz,
    CHECK ((accepted_at IS NULL) = (accepted_by IS NULL)),
    FOREIGN KEY (household_id, created_by) REFERENCES household_members(household_id, user_id),
    FOREIGN KEY (household_id, accepted_by) REFERENCES household_members(household_id, user_id)
);

CREATE INDEX household_invites_open_by_email
    ON household_invitations (household_id, email)
    WHERE accepted_at IS NULL AND revoked_at IS NULL;

CREATE INDEX group_orders_household_recent ON group_orders (household_id, created_at DESC, id);
CREATE INDEX settlements_by_group ON settlements (household_id, group_order_id);
