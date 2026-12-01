CREATE TABLE app_users (
    id uuid PRIMARY KEY,
    email varchar(320) NOT NULL,
    display_name varchar(120) NOT NULL,
    password_hash text,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX app_users_email_unique ON app_users (lower(email));

CREATE TABLE households (
    id uuid PRIMARY KEY,
    name varchar(120) NOT NULL,
    currency char(3) NOT NULL DEFAULT 'INR' CHECK (currency = 'INR'),
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE household_members (
    household_id uuid NOT NULL REFERENCES households(id) ON DELETE CASCADE,
    user_id uuid NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    role varchar(16) NOT NULL CHECK (role IN ('OWNER', 'MANAGER', 'MEMBER')),
    joined_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (household_id, user_id)
);
CREATE INDEX household_members_by_user ON household_members (user_id, household_id);

CREATE TABLE user_preferences (
    user_id uuid PRIMARY KEY REFERENCES app_users(id) ON DELETE CASCADE,
    vegetarian boolean NOT NULL DEFAULT false,
    excluded_allergens text[] NOT NULL DEFAULT ARRAY[]::text[],
    max_prep_minutes smallint CHECK (max_prep_minutes BETWEEN 5 AND 120)
);

CREATE TABLE pantry_items (
    id uuid PRIMARY KEY,
    household_id uuid NOT NULL REFERENCES households(id) ON DELETE CASCADE,
    ingredient varchar(120) NOT NULL,
    unit varchar(4) NOT NULL CHECK (unit IN ('G', 'ML', 'EACH')),
    quantity integer NOT NULL CHECK (quantity >= 0),
    expires_on date,
    low_stock_threshold integer NOT NULL DEFAULT 0 CHECK (low_stock_threshold >= 0),
    updated_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (household_id, id)
);
CREATE INDEX pantry_by_household_expiry ON pantry_items (household_id, expires_on, id) WHERE quantity > 0;

CREATE TABLE inventory_movements (
    id uuid PRIMARY KEY,
    household_id uuid NOT NULL,
    pantry_item_id uuid NOT NULL,
    delta integer NOT NULL CHECK (delta <> 0),
    reason varchar(24) NOT NULL CHECK (reason IN ('INITIAL', 'CONSUMED', 'CORRECTED', 'WASTED', 'RESTOCKED')),
    occurred_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (household_id, pantry_item_id) REFERENCES pantry_items(household_id, id) ON DELETE CASCADE
);
CREATE INDEX inventory_movements_by_household_date ON inventory_movements (household_id, occurred_at DESC);

CREATE TABLE recipes (
    id uuid PRIMARY KEY,
    title varchar(180) NOT NULL,
    vegetarian boolean NOT NULL,
    prep_minutes smallint NOT NULL CHECK (prep_minutes > 0),
    known_allergens text[] NOT NULL DEFAULT ARRAY[]::text[],
    source_url text
);

CREATE TABLE recipe_ingredients (
    recipe_id uuid NOT NULL REFERENCES recipes(id) ON DELETE CASCADE,
    ingredient varchar(120) NOT NULL,
    unit varchar(4) NOT NULL CHECK (unit IN ('G', 'ML', 'EACH')),
    quantity_per_serving integer NOT NULL CHECK (quantity_per_serving > 0),
    PRIMARY KEY (recipe_id, ingredient, unit)
);

CREATE TABLE budgets (
    id uuid PRIMARY KEY,
    household_id uuid NOT NULL REFERENCES households(id) ON DELETE CASCADE,
    starts_on date NOT NULL,
    ends_on date NOT NULL CHECK (ends_on >= starts_on),
    limit_paise bigint NOT NULL CHECK (limit_paise > 0),
    UNIQUE (household_id, starts_on, ends_on),
    UNIQUE (household_id, id)
);

CREATE TABLE meal_plans (
    id uuid PRIMARY KEY,
    household_id uuid NOT NULL REFERENCES households(id) ON DELETE CASCADE,
    budget_id uuid,
    start_on date NOT NULL,
    days smallint NOT NULL CHECK (days BETWEEN 1 AND 7),
    servings smallint NOT NULL CHECK (servings BETWEEN 1 AND 10),
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (household_id, budget_id) REFERENCES budgets(household_id, id),
    UNIQUE (household_id, id)
);
CREATE INDEX meal_plans_by_household_day ON meal_plans (household_id, start_on DESC);

CREATE TABLE meal_plan_entries (
    plan_id uuid NOT NULL REFERENCES meal_plans(id) ON DELETE CASCADE,
    day_offset smallint NOT NULL CHECK (day_offset BETWEEN 0 AND 6),
    recipe_id uuid NOT NULL REFERENCES recipes(id),
    PRIMARY KEY (plan_id, day_offset)
);

CREATE TABLE shopping_lists (
    id uuid PRIMARY KEY,
    household_id uuid NOT NULL REFERENCES households(id) ON DELETE CASCADE,
    plan_id uuid,
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (household_id, plan_id) REFERENCES meal_plans(household_id, id),
    UNIQUE (household_id, id)
);

CREATE TABLE shopping_list_items (
    list_id uuid NOT NULL REFERENCES shopping_lists(id) ON DELETE CASCADE,
    ingredient varchar(120) NOT NULL,
    unit varchar(4) NOT NULL CHECK (unit IN ('G', 'ML', 'EACH')),
    quantity integer NOT NULL CHECK (quantity > 0),
    mandatory boolean NOT NULL DEFAULT true,
    PRIMARY KEY (list_id, ingredient, unit)
);

CREATE TABLE cart_drafts (
    id uuid PRIMARY KEY,
    household_id uuid NOT NULL REFERENCES households(id) ON DELETE CASCADE,
    shopping_list_id uuid,
    state varchar(24) NOT NULL CHECK (state IN ('DRAFT', 'PLANNED', 'REVIEW_REQUIRED', 'APPROVED', 'EXECUTING',
        'CONFIRMED', 'FAILED', 'EXPIRED', 'CANCELLED', 'UNKNOWN_OUTCOME')),
    version integer NOT NULL CHECK (version > 0),
    subtotal_paise bigint NOT NULL DEFAULT 0 CHECK (subtotal_paise >= 0),
    delivery_paise bigint NOT NULL DEFAULT 0 CHECK (delivery_paise >= 0),
    approval_expires_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (household_id, shopping_list_id) REFERENCES shopping_lists(household_id, id),
    UNIQUE (household_id, id)
);
CREATE INDEX cart_drafts_by_household_created ON cart_drafts (household_id, created_at DESC);

CREATE TABLE approval_records (
    household_id uuid NOT NULL,
    cart_id uuid NOT NULL,
    cart_version integer NOT NULL CHECK (cart_version > 0),
    approved_by uuid NOT NULL,
    approved_total_paise bigint NOT NULL CHECK (approved_total_paise >= 0),
    approved_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (household_id, cart_id, cart_version),
    FOREIGN KEY (household_id, cart_id) REFERENCES cart_drafts(household_id, id) ON DELETE CASCADE,
    FOREIGN KEY (household_id, approved_by) REFERENCES household_members(household_id, user_id)
);

CREATE TABLE group_orders (
    id uuid PRIMARY KEY,
    household_id uuid NOT NULL REFERENCES households(id) ON DELETE CASCADE,
    title varchar(120) NOT NULL,
    subtotal_paise bigint NOT NULL CHECK (subtotal_paise >= 0),
    tax_paise bigint NOT NULL DEFAULT 0 CHECK (tax_paise >= 0),
    delivery_paise bigint NOT NULL DEFAULT 0 CHECK (delivery_paise >= 0),
    discount_paise bigint NOT NULL DEFAULT 0 CHECK (discount_paise >= 0),
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK (discount_paise <= subtotal_paise + tax_paise + delivery_paise),
    UNIQUE (household_id, id)
);

CREATE TABLE expense_shares (
    household_id uuid NOT NULL,
    group_order_id uuid NOT NULL,
    member_id uuid NOT NULL,
    weight integer NOT NULL CHECK (weight > 0),
    owed_paise bigint NOT NULL CHECK (owed_paise >= 0),
    paid_paise bigint NOT NULL CHECK (paid_paise >= 0),
    PRIMARY KEY (household_id, group_order_id, member_id),
    FOREIGN KEY (household_id, group_order_id) REFERENCES group_orders(household_id, id) ON DELETE CASCADE,
    FOREIGN KEY (household_id, member_id) REFERENCES household_members(household_id, user_id)
);

CREATE TABLE settlements (
    id uuid PRIMARY KEY,
    household_id uuid NOT NULL,
    group_order_id uuid NOT NULL,
    payer_id uuid NOT NULL,
    payee_id uuid NOT NULL CHECK (payee_id <> payer_id),
    amount_paise bigint NOT NULL CHECK (amount_paise > 0),
    FOREIGN KEY (household_id, group_order_id, payer_id) REFERENCES expense_shares(household_id, group_order_id, member_id) ON DELETE CASCADE,
    FOREIGN KEY (household_id, group_order_id, payee_id) REFERENCES expense_shares(household_id, group_order_id, member_id) ON DELETE CASCADE
);

CREATE TABLE notifications (
    id uuid PRIMARY KEY,
    household_id uuid NOT NULL,
    member_id uuid NOT NULL,
    kind varchar(24) NOT NULL,
    title varchar(120) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    read_at timestamptz,
    FOREIGN KEY (household_id, member_id) REFERENCES household_members(household_id, user_id) ON DELETE CASCADE
);
CREATE INDEX notifications_unread_by_member
    ON notifications (household_id, member_id, created_at DESC) WHERE read_at IS NULL;

CREATE TABLE audit_events (
    id uuid PRIMARY KEY,
    household_id uuid NOT NULL REFERENCES households(id) ON DELETE CASCADE,
    actor_id uuid,
    event_type varchar(48) NOT NULL,
    subject_id uuid,
    occurred_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (household_id, actor_id) REFERENCES household_members(household_id, user_id)
);
CREATE INDEX audit_events_by_household_time ON audit_events (household_id, occurred_at DESC, id);
