package com.intellicart.workspace;

import static com.intellicart.demo.DemoModels.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

@Repository
@Profile("postgres")
class WorkspaceStore {
    private static final TypeReference<List<CartItem>> CART_LINES = new TypeReference<>() {};
    private final JdbcClient sql;
    private final ObjectMapper json;
    private final Clock clock;

    WorkspaceStore(JdbcClient sql, ObjectMapper json, Clock clock) {
        this.sql = sql;
        this.json = json;
        this.clock = clock;
    }

    Workspace load(UUID household) {
        return sql.sql("""
            SELECT h.name, (SELECT count(*) FROM household_members m WHERE m.household_id = h.id) AS members,
                   s.current_plan_id, s.current_cart_id, coalesce(s.last_cart_version, 0) AS last_version
            FROM households h LEFT JOIN household_workspace_state s ON s.household_id = h.id
            WHERE h.id = :household
            """).param("household", household).query((row, index) ->
                new Workspace(row.getString("name"), row.getInt("members"), uuid(row, "current_plan_id"),
                    uuid(row, "current_cart_id"), row.getInt("last_version")))
            .optional().orElseThrow(() -> new ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "Household not found."));
    }

    Workspace lock(UUID household) {
        sql.sql("SELECT id FROM households WHERE id = :household FOR UPDATE")
            .param("household", household).query(UUID.class).single();
        sql.sql("""
            INSERT INTO household_workspace_state(household_id) VALUES (:household) ON CONFLICT DO NOTHING
            """).param("household", household).update();
        return load(household);
    }

    List<Pantry> pantry(UUID household) {
        return sql.sql("""
            SELECT id, ingredient, quantity, unit, expires_on, low_stock_threshold
            FROM pantry_items WHERE household_id = :household
            ORDER BY expires_on NULLS LAST, ingredient, id
            """).param("household", household).query((row, index) -> pantry(row)).list();
    }

    Optional<Pantry> pantryItem(UUID household, UUID id) {
        return sql.sql("""
            SELECT id, ingredient, quantity, unit, expires_on, low_stock_threshold
            FROM pantry_items WHERE household_id = :household AND id = :id
            """).param("household", household).param("id", id).query((row, index) -> pantry(row)).optional();
    }

    void insertPantry(UUID household, UUID id, PantryRequest item) {
        sql.sql("""
            INSERT INTO pantry_items (id, household_id, ingredient, quantity, unit, expires_on, low_stock_threshold)
            VALUES (:id, :household, :name, :quantity, :unit, :expires, :threshold)
            """).param("id", id).param("household", household).param("name", item.name().strip())
            .param("quantity", item.quantity()).param("unit", item.unit().name()).param("expires", item.expiresOn())
            .param("threshold", item.lowStockThreshold()).update();
    }

    void setQuantity(UUID household, UUID id, int quantity) {
        sql.sql("""
            UPDATE pantry_items SET quantity = :quantity, updated_at = now()
            WHERE household_id = :household AND id = :id
            """).param("household", household).param("id", id).param("quantity", quantity).update();
    }

    void recordMovement(UUID household, UUID item, int delta, String reason) {
        if (delta != 0) {
            sql.sql("""
                INSERT INTO inventory_movements (id, household_id, pantry_item_id, delta, reason, occurred_at)
                VALUES (:id, :household, :item, :delta, :reason, :now)
                """).param("id", UUID.randomUUID()).param("household", household).param("item", item)
                .param("delta", delta).param("reason", reason).param("now", offset(clock.instant())).update();
        }
    }

    Optional<SavedPlan> plan(UUID household, UUID id) {
        if (id == null) return Optional.empty();
        return sql.sql("""
            SELECT request_snapshot, result_snapshot FROM meal_plans
            WHERE household_id = :household AND id = :id
            """).param("household", household).param("id", id).query((row, index) ->
                new SavedPlan(decode(row.getString("request_snapshot"), PlanRequest.class),
                    decode(row.getString("result_snapshot"), Plan.class))).optional();
    }

    void savePlan(UUID household, PlanRequest request, Plan plan, LocalDate today) {
        UUID planId = UUID.randomUUID();
        UUID listId = UUID.randomUUID();
        LocalDate start = weekStart(today);
        UUID budgetId = sql.sql("""
            INSERT INTO budgets (id, household_id, starts_on, ends_on, limit_paise)
            VALUES (:id, :household, :start, :end, :limit)
            ON CONFLICT (household_id, starts_on, ends_on) DO UPDATE SET limit_paise = excluded.limit_paise
            RETURNING id
            """).param("id", UUID.randomUUID()).param("household", household).param("start", start)
            .param("end", start.plusDays(6)).param("limit", request.budgetPaise()).query(UUID.class).single();
        sql.sql("""
            INSERT INTO meal_plans (id, household_id, budget_id, start_on, days, servings, request_snapshot, result_snapshot)
            VALUES (:id, :household, :budget, :today, :days, :servings, CAST(:request AS jsonb), CAST(:result AS jsonb))
            """).param("id", planId).param("household", household).param("budget", budgetId).param("today", today)
            .param("days", request.days()).param("servings", request.servings()).param("request", encode(request))
            .param("result", encode(plan)).update();
        sql.sql("""
            INSERT INTO shopping_lists (id, household_id, plan_id) VALUES (:id, :household, :plan)
            """).param("id", listId).param("household", household).param("plan", planId).update();
        for (Need need : plan.needs()) {
            sql.sql("""
                INSERT INTO shopping_list_items (list_id, ingredient, unit, quantity, mandatory)
                VALUES (:list, :ingredient, :unit, :quantity, :mandatory)
                """).param("list", listId).param("ingredient", need.ingredient()).param("unit", need.unit().name())
                .param("quantity", need.quantity()).param("mandatory", need.mandatory()).update();
        }
        sql.sql("UPDATE household_workspace_state SET current_plan_id = :plan WHERE household_id = :household")
            .param("plan", planId).param("household", household).update();
    }

    long budget(UUID household, LocalDate today, long fallback) {
        return sql.sql("""
            SELECT limit_paise FROM budgets
            WHERE household_id = :household AND starts_on = :start AND ends_on = :end
            """).param("household", household).param("start", weekStart(today)).param("end", weekStart(today).plusDays(6))
            .query(Long.class).optional().orElse(fallback);
    }

    Optional<Cart> cart(UUID household, UUID id) {
        if (id == null) return Optional.empty();
        return sql.sql("""
            SELECT * FROM cart_drafts WHERE household_id = :household AND id = :id
            """).param("household", household).param("id", id).query((row, index) -> cart(row)).optional();
    }

    Optional<Cart> operation(UUID household, String key) {
        return sql.sql("""
            SELECT * FROM cart_drafts WHERE household_id = :household AND simulation_key = :key
            """).param("household", household).param("key", key).query((row, index) -> cart(row)).optional();
    }

    void insertCart(UUID household, Cart cart, UUID linkedPlan) {
        UUID id = UUID.fromString(cart.id());
        sql.sql("""
            INSERT INTO cart_drafts
                (id, household_id, shopping_list_id, state, version, subtotal_paise, delivery_paise,
                 approval_expires_at, line_items, delivery_label)
            VALUES (:id, :household,
                (SELECT id FROM shopping_lists WHERE household_id = :household AND plan_id = :plan),
                :state, :version, :subtotal, :delivery, :expires, CAST(:items AS jsonb), :label)
            """).param("id", id).param("household", household).param("plan", linkedPlan)
            .param("state", cart.state().name()).param("version", cart.version()).param("subtotal", cart.subtotalPaise())
            .param("delivery", cart.deliveryFeePaise()).param("expires", offset(cart.expiresAt()))
            .param("items", encode(cart.items())).param("label", cart.deliveryLabel()).update();
        sql.sql("""
            UPDATE household_workspace_state SET current_cart_id = :id, last_cart_version = :version
            WHERE household_id = :household
            """).param("id", id).param("version", cart.version()).param("household", household).update();
    }

    void updateCart(UUID household, Cart cart) {
        sql.sql("""
            UPDATE cart_drafts SET state = :state WHERE household_id = :household AND id = :id
            """).param("state", cart.state().name()).param("household", household)
            .param("id", UUID.fromString(cart.id())).update();
    }

    void recordApproval(UUID household, UUID actor, Cart cart) {
        sql.sql("""
            INSERT INTO approval_records (household_id, cart_id, cart_version, approved_by, approved_total_paise)
            VALUES (:household, :cart, :version, :actor, :total)
            """).param("household", household).param("cart", UUID.fromString(cart.id()))
            .param("version", cart.version()).param("actor", actor).param("total", cart.totalPaise()).update();
    }

    boolean approvedBy(UUID household, UUID actor, Cart cart) {
        return Boolean.TRUE.equals(sql.sql("""
            SELECT EXISTS(SELECT 1 FROM approval_records
                WHERE household_id = :household AND cart_id = :cart AND cart_version = :version AND approved_by = :actor)
            """).param("household", household).param("cart", UUID.fromString(cart.id()))
            .param("version", cart.version()).param("actor", actor).query(Boolean.class).single());
    }

    void recordConfirmation(UUID household, Cart cart, String key) {
        sql.sql("""
            UPDATE cart_drafts SET state = :state, confirmation_id = :receipt, simulation_key = :key, confirmed_at = :now
            WHERE household_id = :household AND id = :id
            """).param("state", cart.state().name()).param("receipt", cart.confirmationId()).param("key", key)
            .param("now", offset(clock.instant())).param("household", household)
            .param("id", UUID.fromString(cart.id())).update();
    }

    void audit(UUID household, UUID actor, String action, UUID target) {
        sql.sql("""
            INSERT INTO audit_events (id, household_id, actor_id, event_type, subject_id)
            VALUES (:id, :household, :actor, :action, :target)
            """).param("id", UUID.randomUUID()).param("household", household).param("actor", actor)
            .param("action", action).param("target", target).update();
    }

    void insertSpending(UUID household, UUID actor, WorkspaceModels.SpendingRequest request) {
        sql.sql("""
            INSERT INTO household_spending (id, household_id, actor_id, label, amount_paise, spent_on)
            VALUES (:id, :household, :actor, :label, :amount, :date)
            """).param("id", UUID.randomUUID()).param("household", household).param("actor", actor)
            .param("label", request.label().strip()).param("amount", request.amountPaise())
            .param("date", request.spentOn()).update();
    }

    List<WorkspaceModels.SpendingRecord> spending(UUID household, int limit) {
        return sql.sql("""
            SELECT id, label, amount_paise, spent_on FROM household_spending
            WHERE household_id = :household ORDER BY spent_on DESC, created_at DESC, id LIMIT :limit
            """).param("household", household).param("limit", limit)
            .query((row, index) -> new WorkspaceModels.SpendingRecord(uuid(row, "id"), row.getString("label"),
                row.getLong("amount_paise"), row.getObject("spent_on", LocalDate.class))).list();
    }

    List<DatedSpending> totals(UUID household, LocalDate since) {
        return sql.sql("""
            SELECT date_trunc('week', spent_on)::date AS week, coalesce(sum(amount_paise), 0) AS spent
            FROM household_spending WHERE household_id = :household AND spent_on >= :since
            GROUP BY date_trunc('week', spent_on)
            """).param("household", household).param("since", since)
            .query((row, index) -> new DatedSpending(row.getObject("week", LocalDate.class), row.getLong("spent"))).list();
    }

    long countConfirmed(UUID household) {
        return sql.sql("SELECT count(*) FROM cart_drafts WHERE household_id = :household AND state = 'CONFIRMED'")
            .param("household", household).query(Long.class).single();
    }

    long countMovements(UUID household) {
        return sql.sql("SELECT count(*) FROM inventory_movements WHERE household_id = :household")
            .param("household", household).query(Long.class).single();
    }

    List<Consumption> consumption(UUID household, LocalDate since) {
        return sql.sql("""
            SELECT lower(regexp_replace(trim(p.ingredient), '\\s+', ' ', 'g')) AS ingredient, p.unit, sum(-m.delta) AS used,
                   count(DISTINCT (m.occurred_at AT TIME ZONE 'Asia/Kolkata')::date) AS samples
            FROM inventory_movements m JOIN pantry_items p ON p.household_id=m.household_id AND p.id=m.pantry_item_id
            WHERE m.household_id = :household AND m.reason = 'CONSUMED'
              AND m.occurred_at >= :since
            GROUP BY 1, 2 ORDER BY 1, 2
            """).param("household", household).param("since", since.atStartOfDay(clock.getZone()).toOffsetDateTime())
            .query((row, index) -> new Consumption(row.getString("ingredient"), Unit.valueOf(row.getString("unit")),
                row.getLong("used"), row.getInt("samples"))).list();
    }

    List<WorkspaceModels.AssistantHistory> history(UUID household, UUID user, Instant since) {
        return sql.sql("""
            SELECT id, message, reply, created_at FROM assistant_history
            WHERE household_id = :household AND user_id = :user AND created_at >= :since
            ORDER BY created_at DESC, id DESC LIMIT 50
            """).param("household", household).param("user", user).param("since", offset(since))
            .query((row, index) -> new WorkspaceModels.AssistantHistory(uuid(row, "id"), row.getString("message"),
                decode(row.getString("reply"), WorkspaceModels.AssistantReply.class), instant(row, "created_at"))).list();
    }

    void saveHistory(UUID household, UUID user, String message, WorkspaceModels.AssistantReply reply) {
        sql.sql("""
            INSERT INTO assistant_history (id, household_id, user_id, message, reply, created_at)
            VALUES (:id, :household, :user, :message, CAST(:reply AS jsonb), :created)
            """).param("id", UUID.randomUUID()).param("household", household).param("user", user)
            .param("message", message).param("reply", encode(reply)).param("created", offset(clock.instant())).update();
        sql.sql("""
            DELETE FROM assistant_history WHERE household_id = :household AND user_id = :user AND id IN (
                SELECT id FROM assistant_history WHERE household_id = :household AND user_id = :user
                ORDER BY created_at DESC, id DESC OFFSET 50)
            """).param("household", household).param("user", user).update();
    }

    void clearHistory(UUID household, UUID user) {
        sql.sql("DELETE FROM assistant_history WHERE household_id = :household AND user_id = :user")
            .param("household", household).param("user", user).update();
    }

    void removeOldHistory(Instant oldest) {
        sql.sql("DELETE FROM assistant_history WHERE created_at < :oldest").param("oldest", offset(oldest)).update();
    }

    static LocalDate weekStart(LocalDate date) {
        return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private Pantry pantry(ResultSet row) throws SQLException {
        return new Pantry(row.getString("id"), row.getString("ingredient"), row.getInt("quantity"),
            Unit.valueOf(row.getString("unit")), row.getObject("expires_on", LocalDate.class), row.getInt("low_stock_threshold"));
    }

    private Cart cart(ResultSet row) throws SQLException {
        long subtotal = row.getLong("subtotal_paise");
        long delivery = row.getLong("delivery_paise");
        try {
            return new Cart(row.getString("id"), CartState.valueOf(row.getString("state")), row.getInt("version"),
                json.readValue(row.getString("line_items"), CART_LINES), subtotal, delivery, Math.addExact(subtotal, delivery),
                row.getString("delivery_label"), instant(row, "approval_expires_at"), row.getString("confirmation_id"));
        } catch (JsonProcessingException corrupt) {
            throw new IllegalStateException("Stored cart lines could not be read.", corrupt);
        }
    }

    private static UUID uuid(ResultSet row, String column) throws SQLException {
        return row.getObject(column, UUID.class);
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        OffsetDateTime value = row.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime offset(Instant value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }

    private String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException corrupt) {
            throw new IllegalStateException("Workspace data could not be stored.", corrupt);
        }
    }

    private <T> T decode(String value, Class<T> type) {
        try {
            return json.readValue(value, type);
        } catch (JsonProcessingException corrupt) {
            throw new IllegalStateException("Stored workspace data could not be read.", corrupt);
        }
    }

    record Workspace(String name, int members, UUID planId, UUID cartId, int lastVersion) {}
    record SavedPlan(PlanRequest request, Plan result) {}
    record DatedSpending(LocalDate week, long amountPaise) {}
    record Consumption(String ingredient, Unit unit, long amount, int samples) {}
}
