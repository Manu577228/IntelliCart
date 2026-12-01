package com.intellicart.demo;

import static com.intellicart.demo.DemoFixtures.DELIVERY_FEE_PAISE;
import static com.intellicart.demo.DemoFixtures.HOUSEHOLD_BUDGET_PAISE;
import static com.intellicart.demo.DemoFixtures.STARTING_SPEND_PAISE;
import static com.intellicart.demo.DemoModels.*;

import com.intellicart.algorithms.MealPlanner;
import com.intellicart.algorithms.PackOptimizer;
import com.intellicart.approval.CartWorkflow;
import com.intellicart.pantry.PantryInsights;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class DemoSession {
    private static final PackOptimizer OPTIMIZER = new PackOptimizer(DemoFixtures.CATALOG);
    private static final MealPlanner PLANNER = new MealPlanner(DemoFixtures.RECIPES, OPTIMIZER, DELIVERY_FEE_PAISE);
    private static final DateTimeFormatter WEEK_LABEL = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);
    private static final Comparator<Pantry> BY_EXPIRY = Comparator.comparing(Pantry::expiresOn,
        Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(Pantry::name).thenComparing(Pantry::id);
    private static final int MAX_PANTRY_ITEMS = 100;
    private static final int MAX_MOVEMENTS = 250;
    private static final int MAX_CONFIRMATIONS = 100;

    private final Clock clock;
    private final Map<String, Pantry> stock = new LinkedHashMap<>();
    private final Map<String, Cart> confirmations = new LinkedHashMap<>();
    private final List<Movement> movements = new ArrayList<>();
    private final List<AuditEvent> audit = new ArrayList<>();
    private int version;
    private PlanRequest lastPlanRequest;
    private Plan plan;
    private Cart cart;
    private long inventoryAdjustments;
    private long confirmedSpend;
    private Instant rateWindowStarted;
    private int writes;

    DemoSession(Clock clock) {
        this.clock = clock;
        reset();
    }

    synchronized Dashboard reset() {
        stock.clear();
        confirmations.clear();
        movements.clear();
        audit.clear();
        inventoryAdjustments = 0;
        confirmedSpend = 0;
        LocalDate today = LocalDate.now(clock);
        DemoFixtures.pantry(today).forEach(item -> stock.put(item.id(), item));
        movements.addAll(List.of(new Movement("rice", Unit.G, -180, today.minusDays(1)),
            new Movement("rice", Unit.G, -140, today.minusDays(3)), new Movement("rice", Unit.G, -100, today.minusDays(5)),
            new Movement("oats", Unit.G, -95, today.minusDays(1)), new Movement("oats", Unit.G, -80, today.minusDays(4))));
        cart = CartWorkflow.draft(++version);
        lastPlanRequest = new PlanRequest(7, 2, true, List.of(), 35, HOUSEHOLD_BUDGET_PAISE);
        refreshPlan();
        return dashboard();
    }

    synchronized void countWrite() {
        Instant now = clock.instant();
        if (rateWindowStarted == null || !now.isBefore(rateWindowStarted.plusSeconds(60))) {
            rateWindowStarted = now;
            writes = 0;
        }
        if (writes >= 60) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "The demo write limit was reached. Try again in a minute.");
        }
        writes++;
    }

    synchronized Dashboard dashboard() {
        List<Pantry> items = pantry();
        Analytics summary = analytics();
        Cart currentCart = cart();
        int expiring = (int) items.stream().filter(this::expiringSoon).count();
        return new Dashboard("Maple Household", 2, summary.budgetPaise(), summary.spentPaise(), items.size(), expiring,
            plan == null ? 0 : plan.meals().size(), plan == null ? 0 : plan.needs().size(), items, plan, currentCart, summary);
    }

    synchronized List<Pantry> pantry() {
        return stock.values().stream().sorted(BY_EXPIRY).toList();
    }

    synchronized List<Pantry> add(PantryRequest request) {
        if (stock.size() >= MAX_PANTRY_ITEMS) {
            throw new IllegalStateException("The demo pantry is full.");
        }
        String id = UUID.randomUUID().toString();
        var item = new Pantry(id, request.name().strip(), request.quantity(), request.unit(),
            request.expiresOn(), request.lowStockThreshold());
        stock.put(id, item);
        movement(item, request.quantity());
        refreshPlan();
        invalidatePendingCart();
        return pantry();
    }

    synchronized List<Pantry> adjust(String id, int delta) {
        Pantry existing = stock.get(id);
        if (existing == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Pantry item not found.");
        }
        int quantity = existing.quantity() + delta;
        if (delta == 0 || quantity < 0 || quantity > 20_000) {
            throw new IllegalArgumentException("Enter a nonzero adjustment that keeps stock between 0 and 20,000 units.");
        }
        stock.put(id, new Pantry(id, existing.name(), quantity, existing.unit(), existing.expiresOn(), existing.lowStockThreshold()));
        movement(existing, delta);
        refreshPlan();
        invalidatePendingCart();
        return pantry();
    }

    private void movement(Pantry item, int delta) {
        if (delta != 0) {
            if (movements.size() >= MAX_MOVEMENTS) {
                movements.removeFirst();
            }
            movements.add(new Movement(PackOptimizer.normalizedName(item.name()), item.unit(), delta, LocalDate.now(clock)));
            inventoryAdjustments++;
        }
    }

    synchronized Plan currentPlan() {
        return plan;
    }

    synchronized Plan plan(PlanRequest request) {
        lastPlanRequest = request;
        refreshPlan();
        invalidatePendingCart();
        return plan;
    }

    private void refreshPlan() {
        plan = PLANNER.plan(lastPlanRequest, pantry(), LocalDate.now(clock));
    }

    synchronized Optimization optimize(OptimizeRequest request) {
        if (request.selections() != null) {
            if (request.needs() != null) {
                throw new IllegalArgumentException("Send either ingredient needs or product selections.");
            }
            return OPTIMIZER.priceSelections(request.selections(), request.budgetPaise());
        }
        var needs = request.needs() == null ? plan.needs() : request.needs();
        return OPTIMIZER.optimize(needs, request.budgetPaise());
    }

    synchronized Cart cart() {
        cart = CartWorkflow.expire(cart, clock.instant());
        return cart;
    }

    synchronized Cart review(OptimizeRequest request) {
        if (request.budgetPaise() <= DELIVERY_FEE_PAISE) {
            throw new IllegalArgumentException("The budget must cover the simulated delivery fee and at least one item.");
        }
        var subtotalRequest = new OptimizeRequest(request.budgetPaise() - DELIVERY_FEE_PAISE, request.needs(), request.selections());
        Optimization pricing = optimize(subtotalRequest);
        if (pricing.items().isEmpty() || pricing.remainingPaise() < 0 || pricing.unfulfilled().stream().anyMatch(Need::mandatory)) {
            throw new IllegalArgumentException("The selected items and delivery fee must fit the budget and fulfill all mandatory ingredients.");
        }
        invalidatePendingCart();
        cart = CartWorkflow.review(CartWorkflow.draft(++version), pricing.items(), pricing.totalPaise(),
            DELIVERY_FEE_PAISE, clock.instant());
        auditCart();
        return cart;
    }

    synchronized Cart approve(ApprovalRequest request) {
        cart = CartWorkflow.approve(cart(), request.version(), request.accepted(), clock.instant());
        auditCart();
        return cart;
    }

    synchronized Cart simulate(SimulateRequest request) {
        Cart replay = confirmations.get(request.idempotencyKey());
        if (replay != null) {
            if (replay.version() != request.version()) {
                throw new IllegalStateException("That simulation key already belongs to a different cart version.");
            }
            return replay;
        }
        if (confirmations.size() >= MAX_CONFIRMATIONS) {
            throw new IllegalStateException("This demo session has reached its confirmation limit. Reset the demo to continue.");
        }
        Cart confirmed = CartWorkflow.executeSimulation(cart(), request.version(), clock.instant());
        confirmations.put(request.idempotencyKey(), confirmed);
        confirmedSpend += confirmed.totalPaise();
        cart = confirmed;
        auditCart();
        return confirmed;
    }

    synchronized Cart cancel() {
        cart = CartWorkflow.cancel(cart());
        auditCart();
        return cart;
    }

    private void invalidatePendingCart() {
        Cart current = cart();
        if (current.state() == CartState.REVIEW_REQUIRED || current.state() == CartState.APPROVED) {
            cart = CartWorkflow.cancel(current);
            auditCart();
        }
    }

    private void auditCart() {
        if (audit.size() >= MAX_MOVEMENTS) {
            audit.removeFirst();
        }
        audit.add(new AuditEvent(cart.id(), cart.version(), cart.state(), clock.instant()));
    }

    synchronized List<Notification> notifications() {
        return PantryInsights.notifications(pantry(), LocalDate.now(clock));
    }

    private boolean expiringSoon(Pantry item) {
        return PantryInsights.expiringSoon(item, LocalDate.now(clock));
    }

    synchronized Analytics analytics() {
        LocalDate today = LocalDate.now(clock);
        return new Analytics(List.of(new Spending(today.minusWeeks(3).format(WEEK_LABEL), 53_900),
            new Spending(today.minusWeeks(2).format(WEEK_LABEL), 74_200),
            new Spending(today.minusWeeks(1).format(WEEK_LABEL), 61_300),
            new Spending("This week", STARTING_SPEND_PAISE + confirmedSpend)),
            STARTING_SPEND_PAISE + confirmedSpend, HOUSEHOLD_BUDGET_PAISE, confirmations.size(), inventoryAdjustments);
    }

    synchronized Map<String, Object> export() {
        return Map.of("mode", "synthetic-demo", "dashboard", dashboard(),
            "movements", List.copyOf(movements), "cartEvents", List.copyOf(audit),
            "confirmedCarts", List.copyOf(confirmations.values()));
    }

    synchronized List<Forecast> forecast() {
        LocalDate since = LocalDate.now(clock).minusDays(6);
        var amounts = new LinkedHashMap<MovementKey, Integer>();
        var sampleDays = new LinkedHashMap<MovementKey, HashSet<LocalDate>>();
        for (Movement movement : movements) {
            if (movement.delta() < 0 && !movement.date().isBefore(since)) {
                var key = new MovementKey(movement.ingredient(), movement.unit());
                amounts.merge(key, -movement.delta(), Integer::sum);
                sampleDays.computeIfAbsent(key, ignored -> new HashSet<>()).add(movement.date());
            }
        }
        return amounts.entrySet().stream().map(entry -> {
            MovementKey key = entry.getKey();
            int samples = sampleDays.get(key).size();
            double perDay = entry.getValue() / 7.0;
            int inventory = pantry().stream().filter(item -> item.unit() == key.unit()
                    && PackOptimizer.normalizedName(item.name()).equals(key.ingredient())
                    && (item.expiresOn() == null || !item.expiresOn().isBefore(LocalDate.now(clock))))
                .mapToInt(Pantry::quantity).sum();
            return new Forecast(key.ingredient(), key.unit(), samples, perDay,
                inventory / perDay, samples >= 5 ? "MEDIUM" : "LOW");
        }).toList();
    }

    private record AuditEvent(String cartId, int version, CartState state, Instant occurredAt) {}
    private record Movement(String ingredient, Unit unit, int delta, LocalDate date) {}
    private record MovementKey(String ingredient, Unit unit) {}
}
