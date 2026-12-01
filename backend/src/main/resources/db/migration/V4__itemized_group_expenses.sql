ALTER TABLE expense_shares
    ADD COLUMN item_paise bigint,
    ADD COLUMN tax_paise bigint,
    ADD COLUMN delivery_paise bigint,
    ADD COLUMN discount_paise bigint,
    ADD CONSTRAINT expense_share_breakdown_valid CHECK (
        num_nonnulls(item_paise, tax_paise, delivery_paise, discount_paise) = 0
        OR (
            num_nonnulls(item_paise, tax_paise, delivery_paise, discount_paise) = 4
            AND item_paise >= 0 AND tax_paise >= 0 AND delivery_paise >= 0 AND discount_paise >= 0
            AND item_paise + tax_paise + delivery_paise - discount_paise = owed_paise
        )
    );

CREATE TABLE group_expense_items (
    household_id uuid NOT NULL,
    group_order_id uuid NOT NULL,
    item_index smallint NOT NULL CHECK (item_index BETWEEN 0 AND 29),
    name varchar(120) NOT NULL,
    amount_paise bigint NOT NULL CHECK (amount_paise BETWEEN 1 AND 10000000),
    PRIMARY KEY (household_id, group_order_id, item_index),
    FOREIGN KEY (household_id, group_order_id) REFERENCES group_orders(household_id, id) ON DELETE CASCADE
);

CREATE TABLE group_expense_item_allocations (
    household_id uuid NOT NULL,
    group_order_id uuid NOT NULL,
    item_index smallint NOT NULL,
    member_id uuid NOT NULL,
    weight integer NOT NULL CHECK (weight BETWEEN 1 AND 1000),
    owed_paise bigint NOT NULL CHECK (owed_paise >= 0),
    PRIMARY KEY (household_id, group_order_id, item_index, member_id),
    FOREIGN KEY (household_id, group_order_id, item_index)
        REFERENCES group_expense_items(household_id, group_order_id, item_index) ON DELETE CASCADE,
    FOREIGN KEY (household_id, group_order_id, member_id)
        REFERENCES expense_shares(household_id, group_order_id, member_id) ON DELETE CASCADE
);

CREATE TABLE group_meal_preferences (
    household_id uuid NOT NULL,
    group_order_id uuid NOT NULL,
    member_id uuid NOT NULL,
    vegetarian boolean NOT NULL,
    excluded_allergens text[] NOT NULL DEFAULT ARRAY[]::text[],
    max_prep_minutes smallint CHECK (max_prep_minutes BETWEEN 5 AND 120),
    PRIMARY KEY (household_id, group_order_id, member_id),
    FOREIGN KEY (household_id, group_order_id)
        REFERENCES group_orders(household_id, id) ON DELETE CASCADE,
    FOREIGN KEY (household_id, member_id)
        REFERENCES household_members(household_id, user_id) ON DELETE CASCADE
);
