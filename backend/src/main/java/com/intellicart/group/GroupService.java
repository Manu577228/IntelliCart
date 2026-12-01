package com.intellicart.group;

import static com.intellicart.group.GroupModels.*;

import com.intellicart.algorithms.ExpenseSettlement;
import com.intellicart.demo.DemoModels.Member;
import com.intellicart.demo.DemoModels.Settlement;
import com.intellicart.demo.DemoModels.Share;
import com.intellicart.demo.DemoModels.Split;
import com.intellicart.household.HouseholdAccess.Membership;
import com.intellicart.identity.AccountModels.Preferences;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("postgres")
class GroupService {
    private static final String GROUP_COLUMNS = """
        SELECT id, title, created_at, subtotal_paise, tax_paise, delivery_paise, discount_paise
          FROM group_orders WHERE household_id = ?
        """;

    private final JdbcTemplate jdbc;

    GroupService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    List<GroupView> list(Membership membership) {
        List<GroupRow> groups = jdbc.query(GROUP_COLUMNS + " ORDER BY created_at DESC, id", GroupService::mapGroup,
            membership.householdId());
        return views(membership.householdId(), null, groups);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    GroupView get(Membership membership, UUID groupId) {
        return getView(membership.householdId(), groupId);
    }

    @Transactional
    GroupView create(Membership membership, String name) {
        UUID householdId = membership.householdId();
        jdbc.queryForObject("SELECT id FROM households WHERE id = ? FOR NO KEY UPDATE", UUID.class, householdId);
        Integer total = jdbc.queryForObject("SELECT count(*) FROM group_orders WHERE household_id = ?", Integer.class, householdId);
        if (total != null && total >= 50) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A household can hold at most 50 groups.");
        }
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO group_orders (id, household_id, title, subtotal_paise) VALUES (?, ?, ?, 0)",
            id, householdId, name.strip());
        audit(membership, "GROUP_CREATED", id);
        return getView(householdId, id);
    }

    @Transactional
    GroupView rename(Membership membership, UUID groupId, String name) {
        if (jdbc.update("UPDATE group_orders SET title = ? WHERE household_id = ? AND id = ?",
            name.strip(), membership.householdId(), groupId) == 0) {
            throw missingGroup();
        }
        audit(membership, "GROUP_RENAMED", groupId);
        return getView(membership.householdId(), groupId);
    }

    @Transactional
    GroupView settle(Membership membership, UUID groupId, SettlementRequest request) {
        UUID householdId = membership.householdId();
        lockGroup(householdId, groupId);
        var members = people(householdId);
        var memberIds = members.stream().map(MemberView::userId).collect(Collectors.toSet());
        var selected = new HashSet<UUID>();
        for (Contribution entry : request.members()) {
            if (!memberIds.contains(entry.userId()) || !selected.add(entry.userId())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select distinct members belonging to this household.");
            }
        }
        Bill bill = bill(request);
        var contributors = request.members().stream().sorted(Comparator.comparing(Contribution::userId)).toList();
        var weights = contributors.stream().collect(Collectors.toMap(Contribution::userId, Contribution::weight));
        ItemizedExpense.Result invoice = request.items() == null ? null : itemize(contributors, request.items(), bill);
        Split split = invoice == null ? splitUnitemized(contributors, bill.total()) : invoice.split();

        jdbc.update("DELETE FROM group_expense_items WHERE household_id = ? AND group_order_id = ?", householdId, groupId);
        jdbc.update("DELETE FROM expense_shares WHERE household_id = ? AND group_order_id = ?", householdId, groupId);
        jdbc.update("""
            UPDATE group_orders SET subtotal_paise = ?, tax_paise = ?, delivery_paise = ?, discount_paise = ?
             WHERE household_id = ? AND id = ?
            """, bill.subtotal(), bill.tax(), bill.delivery(), bill.discount(), householdId, groupId);
        for (Share share : split.shares()) {
            UUID user = UUID.fromString(share.name());
            ItemizedExpense.Breakdown charge = invoice == null ? null : invoice.breakdowns().get(user);
            jdbc.update("""
                INSERT INTO expense_shares (household_id, group_order_id, member_id, weight, owed_paise, paid_paise,
                    item_paise, tax_paise, delivery_paise, discount_paise) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, householdId, groupId, user, weights.get(user), share.owedPaise(), share.paidPaise(),
                charge == null ? null : charge.item(), charge == null ? null : charge.tax(),
                charge == null ? null : charge.delivery(), charge == null ? null : charge.discount());
        }
        if (invoice != null) {
            writeItems(householdId, groupId, invoice.items());
        }
        for (Settlement payment : split.settlements()) {
            jdbc.update("""
                INSERT INTO settlements (id, household_id, group_order_id, payer_id, payee_id, amount_paise)
                     VALUES (?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), householdId, groupId, UUID.fromString(payment.from()),
                UUID.fromString(payment.to()), payment.amountPaise());
        }
        audit(membership, "GROUP_SETTLED", groupId);
        return getView(householdId, groupId);
    }

    @Transactional
    GroupView savePreferences(Membership member, UUID groupId, Preferences form) {
        UUID householdId = member.householdId();
        lockGroup(householdId, groupId);
        Preferences saved = form.normalized();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                INSERT INTO group_meal_preferences (household_id, group_order_id, member_id, vegetarian,
                    excluded_allergens, max_prep_minutes) VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (household_id, group_order_id, member_id) DO UPDATE
                   SET vegetarian = excluded.vegetarian, excluded_allergens = excluded.excluded_allergens,
                       max_prep_minutes = excluded.max_prep_minutes
                """);
            statement.setObject(1, householdId);
            statement.setObject(2, groupId);
            statement.setObject(3, member.userId());
            statement.setBoolean(4, saved.vegetarian());
            statement.setArray(5, connection.createArrayOf("text", saved.excludedAllergens().toArray(String[]::new)));
            statement.setObject(6, saved.maxPrepMinutes(), Types.SMALLINT);
            return statement;
        });
        audit(member, "GROUP_PREFERENCES_SAVED", groupId);
        return getView(householdId, groupId);
    }

    @Transactional
    GroupView removePreferences(Membership member, UUID groupId) {
        UUID householdId = member.householdId();
        lockGroup(householdId, groupId);
        int removed = jdbc.update("""
            DELETE FROM group_meal_preferences WHERE household_id = ? AND group_order_id = ? AND member_id = ?
            """, householdId, groupId, member.userId());
        if (removed != 0) {
            audit(member, "GROUP_PREFERENCES_REMOVED", groupId);
        }
        return getView(householdId, groupId);
    }

    private void writeItems(UUID householdId, UUID groupId, List<ItemizedExpense.Item> items) {
        for (int index = 0; index < items.size(); index++) {
            ItemizedExpense.Item item = items.get(index);
            jdbc.update("""
                INSERT INTO group_expense_items (household_id, group_order_id, item_index, name, amount_paise)
                     VALUES (?, ?, ?, ?, ?)
                """, householdId, groupId, index, item.name(), item.amountPaise());
            for (ItemizedExpense.ItemShare contribution : item.shares()) {
                jdbc.update("""
                    INSERT INTO group_expense_item_allocations
                        (household_id, group_order_id, item_index, member_id, weight, owed_paise)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, householdId, groupId, index, contribution.userId(), contribution.weight(), contribution.owedPaise());
            }
        }
    }

    private void lockGroup(UUID householdId, UUID groupId) {
        if (jdbc.query("SELECT id FROM group_orders WHERE household_id = ? AND id = ? FOR NO KEY UPDATE",
            (rs, row) -> rs.getObject("id", UUID.class), householdId, groupId).isEmpty()) {
            throw missingGroup();
        }
    }

    private GroupView getView(UUID householdId, UUID groupId) {
        List<GroupRow> rows = jdbc.query(GROUP_COLUMNS + " AND id = ?", GroupService::mapGroup, householdId, groupId);
        if (rows.isEmpty()) {
            throw missingGroup();
        }
        return views(householdId, groupId, rows).getFirst();
    }

    private List<GroupView> views(UUID householdId, UUID groupId, List<GroupRow> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        List<MemberView> members = people(householdId);
        Map<UUID, MemberView> people = members.stream().collect(Collectors.toMap(MemberView::userId, Function.identity()));
        String selection = groupId == null ? "" : " AND group_order_id = ?";
        Object[] parameters = groupId == null ? new Object[]{householdId} : new Object[]{householdId, groupId};
        var shares = jdbc.query("""
            SELECT group_order_id, member_id, owed_paise, paid_paise, item_paise, tax_paise, delivery_paise, discount_paise
              FROM expense_shares WHERE household_id = ?
            """ + selection + " ORDER BY group_order_id, member_id", (rs, row) -> {
                UUID userId = rs.getObject("member_id", UUID.class);
                return new ProjectedShare(rs.getObject("group_order_id", UUID.class),
                    new ShareView(userId, display(people, userId), rs.getLong("owed_paise"), rs.getLong("paid_paise"),
                        rs.getObject("item_paise", Long.class), rs.getObject("tax_paise", Long.class),
                        rs.getObject("delivery_paise", Long.class), rs.getObject("discount_paise", Long.class)));
            }, parameters)
            .stream().collect(Collectors.groupingBy(ProjectedShare::group,
                Collectors.mapping(ProjectedShare::share, Collectors.toList())));
        var transfers = jdbc.query("""
            SELECT group_order_id, payer_id, payee_id, amount_paise
              FROM settlements WHERE household_id = ?
            """ + selection + " ORDER BY group_order_id, payer_id, payee_id", (rs, row) -> {
                UUID payer = rs.getObject("payer_id", UUID.class);
                UUID payee = rs.getObject("payee_id", UUID.class);
                return new ProjectedSettlement(rs.getObject("group_order_id", UUID.class),
                    new TransferView(payer, payee, display(people, payer), display(people, payee), rs.getLong("amount_paise")));
            }, parameters)
            .stream().collect(Collectors.groupingBy(ProjectedSettlement::group,
                Collectors.mapping(ProjectedSettlement::payment, Collectors.toList())));

        var items = expenseItems(groupId, parameters, people);
        var preferences = mealPreferences(groupId, parameters, people);
        return rows.stream().map(row -> {
            List<ShareView> allocations = shares.get(row.id());
            SettlementView latest = allocations == null ? null : new SettlementView(row.bill().total(), row.bill().subtotal(),
                row.bill().tax(), row.bill().delivery(), row.bill().discount(), allocations,
                transfers.getOrDefault(row.id(), List.of()), items.getOrDefault(row.id(), List.of()));
            return new GroupView(row.id(), row.name(), row.created(), members, latest,
                preferences.getOrDefault(row.id(), List.of()));
        }).toList();
    }

    private Map<UUID, List<ItemView>> expenseItems(UUID groupId, Object[] parameters, Map<UUID, MemberView> people) {
        String selection = groupId == null ? "" : " AND i.group_order_id = ?";
        List<ProjectedItem> rows = jdbc.query("""
            SELECT i.group_order_id, i.item_index, i.name, i.amount_paise, a.member_id, a.weight, a.owed_paise
              FROM group_expense_items i JOIN group_expense_item_allocations a
              USING (household_id, group_order_id, item_index)
             WHERE i.household_id = ?
            """ + selection + " ORDER BY i.group_order_id, i.item_index, a.member_id", (rs, row) -> {
                UUID userId = rs.getObject("member_id", UUID.class);
                return new ProjectedItem(rs.getObject("group_order_id", UUID.class), rs.getInt("item_index"),
                    rs.getString("name"), rs.getLong("amount_paise"),
                    new ItemMemberView(userId, display(people, userId), rs.getInt("weight"), rs.getLong("owed_paise")));
            }, parameters);
        var grouped = rows.stream().collect(Collectors.groupingBy(
            row -> new LineKey(row.group(), row.index()), LinkedHashMap::new, Collectors.toList()));
        var result = new HashMap<UUID, List<ItemView>>();
        for (List<ProjectedItem> lines : grouped.values()) {
            var line = lines.getFirst();
            result.computeIfAbsent(line.group(), ignored -> new ArrayList<>()).add(new ItemView(line.name(),
                line.amount(), lines.stream().map(ProjectedItem::member).toList()));
        }
        return result;
    }

    private Map<UUID, List<GroupPreference>> mealPreferences(UUID groupId, Object[] parameters, Map<UUID, MemberView> people) {
        String selection = groupId == null ? "" : " AND group_order_id = ?";
        return jdbc.query("""
            SELECT group_order_id, member_id, vegetarian, excluded_allergens, max_prep_minutes
              FROM group_meal_preferences WHERE household_id = ?
            """ + selection + " ORDER BY group_order_id, member_id", (rs, row) -> {
                UUID userId = rs.getObject("member_id", UUID.class);
                var allergens = rs.getArray("excluded_allergens");
                try {
                    return new ProjectedPreference(rs.getObject("group_order_id", UUID.class),
                        new GroupPreference(userId, display(people, userId), rs.getBoolean("vegetarian"),
                            List.of((String[]) allergens.getArray()), rs.getObject("max_prep_minutes", Integer.class)));
                } finally {
                    allergens.free();
                }
            }, parameters).stream().collect(Collectors.groupingBy(ProjectedPreference::group,
                Collectors.mapping(ProjectedPreference::preference, Collectors.toList())));
    }

    private List<MemberView> people(UUID householdId) {
        return jdbc.query("""
            SELECT u.id, u.display_name FROM household_members m JOIN app_users u ON u.id = m.user_id
             WHERE m.household_id = ? ORDER BY lower(u.display_name), u.id
            """, (rs, row) -> new MemberView(rs.getObject("id", UUID.class), rs.getString("display_name")), householdId);
    }

    private static String display(Map<UUID, MemberView> members, UUID id) {
        return members.get(id).displayName();
    }

    private static Split splitUnitemized(List<Contribution> members, long total) {
        var splitById = members.stream().map(entry -> new Member(entry.userId().toString(),
            entry.weight(), entry.paidPaise())).toList();
        try {
            return ExpenseSettlement.calculate(total, splitById);
        } catch (IllegalArgumentException badValue) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, badValue.getMessage());
        }
    }

    private static ItemizedExpense.Result itemize(List<Contribution> members, List<ExpenseItem> items, Bill bill) {
        try {
            return ItemizedExpense.split(members, items, bill.tax(), bill.delivery(), bill.discount());
        } catch (IllegalArgumentException badValue) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, badValue.getMessage());
        }
    }

    private static Bill bill(SettlementRequest request) {
        long tax = amountOrZero(request.taxPaise());
        long delivery = amountOrZero(request.deliveryPaise());
        long discount = amountOrZero(request.discountPaise());
        long subtotal = request.subtotalPaise() == null ? request.totalPaise() - tax - delivery + discount
            : request.subtotalPaise();
        if (request.items() != null) {
            long itemTotal = request.items().stream().mapToLong(ExpenseItem::amountPaise).sum();
            if (subtotal != itemTotal) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expense items must add up to the subtotal.");
            }
        }
        var bill = new Bill(subtotal, tax, delivery, discount);
        if (subtotal < 0 || subtotal > 10_000_000 || bill.total() != request.totalPaise()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Subtotal, taxes, delivery and discount must match the total.");
        }
        return bill;
    }

    private static long amountOrZero(Long value) {
        return value == null ? 0 : value;
    }

    private static GroupRow mapGroup(ResultSet rs, int row) throws SQLException {
        return new GroupRow(rs.getObject("id", UUID.class), rs.getString("title"),
            rs.getObject("created_at", OffsetDateTime.class).toInstant(),
            new Bill(rs.getLong("subtotal_paise"), rs.getLong("tax_paise"), rs.getLong("delivery_paise"),
                rs.getLong("discount_paise")));
    }

    private void audit(Membership member, String event, UUID id) {
        jdbc.update("INSERT INTO audit_events (id, household_id, actor_id, event_type, subject_id) VALUES (?, ?, ?, ?, ?)",
            UUID.randomUUID(), member.householdId(), member.userId(), event, id);
    }

    private static ResponseStatusException missingGroup() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Group not found.");
    }

    private record GroupRow(UUID id, String name, Instant created, Bill bill) {}
    private record Bill(long subtotal, long tax, long delivery, long discount) {
        long total() {
            return subtotal + tax + delivery - discount;
        }
    }
    private record ProjectedShare(UUID group, ShareView share) {}
    private record ProjectedSettlement(UUID group, TransferView payment) {}
    private record LineKey(UUID group, int index) {}
    private record ProjectedItem(UUID group, int index, String name, long amount, ItemMemberView member) {}
    private record ProjectedPreference(UUID group, GroupPreference preference) {}
}
