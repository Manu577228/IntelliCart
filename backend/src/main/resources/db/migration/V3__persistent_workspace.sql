ALTER TABLE meal_plans
    ADD COLUMN request_snapshot jsonb,
    ADD COLUMN result_snapshot jsonb;

ALTER TABLE cart_drafts
    ADD COLUMN line_items jsonb NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN delivery_label varchar(120) NOT NULL DEFAULT 'Simulated household delivery',
    ADD COLUMN confirmation_id varchar(40),
    ADD COLUMN simulation_key varchar(96),
    ADD COLUMN confirmed_at timestamptz;

CREATE UNIQUE INDEX cart_draft_simulation_key_unique ON cart_drafts(household_id, simulation_key)
    WHERE simulation_key IS NOT NULL;

CREATE TABLE household_workspace_state (
    household_id uuid PRIMARY KEY REFERENCES households(id) ON DELETE CASCADE,
    current_plan_id uuid,
    current_cart_id uuid,
    last_cart_version integer NOT NULL DEFAULT 0 CHECK (last_cart_version >= 0),
    FOREIGN KEY (household_id, current_plan_id) REFERENCES meal_plans(household_id, id),
    FOREIGN KEY (household_id, current_cart_id) REFERENCES cart_drafts(household_id, id)
);

CREATE TABLE household_spending (
    id uuid PRIMARY KEY,
    household_id uuid NOT NULL REFERENCES households(id) ON DELETE CASCADE,
    actor_id uuid NOT NULL,
    label varchar(100) NOT NULL,
    amount_paise bigint NOT NULL CHECK (amount_paise BETWEEN 1 AND 10000000),
    spent_on date NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (household_id, actor_id) REFERENCES household_members(household_id, user_id)
);
CREATE INDEX household_spending_by_day ON household_spending(household_id, spent_on DESC, id);

CREATE TABLE assistant_history (
    id uuid PRIMARY KEY,
    household_id uuid NOT NULL,
    user_id uuid NOT NULL,
    message varchar(400) NOT NULL,
    reply jsonb NOT NULL,
    created_at timestamptz NOT NULL,
    FOREIGN KEY (household_id, user_id) REFERENCES household_members(household_id, user_id) ON DELETE CASCADE
);
CREATE INDEX assistant_history_by_owner ON assistant_history(household_id, user_id, created_at DESC, id);
CREATE INDEX assistant_history_by_age ON assistant_history(created_at);
