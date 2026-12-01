package com.intellicart.workspace;

import static com.intellicart.demo.DemoFixtures.DELIVERY_FEE_PAISE;
import static com.intellicart.demo.DemoFixtures.HOUSEHOLD_BUDGET_PAISE;
import static com.intellicart.demo.DemoModels.*;

import com.intellicart.algorithms.MealPlanner;
import com.intellicart.algorithms.PackOptimizer;
import com.intellicart.approval.CartWorkflow;
import com.intellicart.demo.DemoFixtures;
import com.intellicart.household.HouseholdAccess.Membership;
import com.intellicart.pantry.PantryInsights;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("postgres")
@Transactional(readOnly = true)
class WorkspaceService {
    private static final PackOptimizer OPTIMIZER = new PackOptimizer(DemoFixtures.CATALOG);
    private static final MealPlanner PLANNER = new MealPlanner(DemoFixtures.RECIPES, OPTIMIZER, DELIVERY_FEE_PAISE);
    private static final DateTimeFormatter WEEK_LABEL = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);
    private final WorkspaceStore store;
    private final Clock clock;

    WorkspaceService(WorkspaceStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Dashboard dashboard(Membership member) {
        UUID household = member.householdId();
        var workspace = store.load(household);
        var pantry = store.pantry(household);
        var plan = store.plan(household, workspace.planId()).map(WorkspaceStore.SavedPlan::result).orElse(null);
        var analytics = analytics(member);
        int expiring = (int) pantry.stream().filter(item -> PantryInsights.expiringSoon(item, today())).count();
        return new Dashboard(workspace.name(), workspace.members(), analytics.budgetPaise(), analytics.spentPaise(),
            pantry.size(), expiring, plan == null ? 0 : plan.meals().size(), plan == null ? 0 : plan.needs().size(),
            pantry, plan, currentCart(household, workspace), analytics);
    }

    public List<Pantry> pantry(Membership member) {
        return store.pantry(member.householdId());
    }

    @Transactional
    public List<Pantry> addPantry(Membership member, PantryRequest request) {
        UUID household = member.householdId();
        var workspace = store.lock(household);
        if (store.pantry(household).size() >= 250) {
            throw new IllegalStateException("This household has reached 250 pantry lots.");
        }
        UUID id = UUID.randomUUID();
        store.insertPantry(household, id, request);
        store.recordMovement(household, id, request.quantity(), "INITIAL");
        inventoryChanged(member, workspace, id);
        return store.pantry(household);
    }

    @Transactional
    public List<Pantry> adjustPantry(Membership member, UUID item, StockAdjustment request) {
        UUID household = member.householdId();
        var workspace = store.lock(household);
        var existing = store.pantryItem(household, item).orElseThrow(() ->
            new ResponseStatusException(HttpStatus.NOT_FOUND, "Pantry item not found."));
        int quantity = existing.quantity() + request.delta();
        if (request.delta() == 0 || quantity < 0 || quantity > 20_000) {
            throw new IllegalArgumentException("Enter a nonzero adjustment that keeps stock between 0 and 20,000 units.");
        }
        store.setQuantity(household, item, quantity);
        store.recordMovement(household, item, request.delta(), request.delta() < 0 ? "CONSUMED" : "RESTOCKED");
        inventoryChanged(member, workspace, item);
        return store.pantry(household);
    }

    private void inventoryChanged(Membership member, WorkspaceStore.Workspace workspace, UUID item) {
        UUID household = member.householdId();
        store.plan(household, workspace.planId()).ifPresent(existing -> {
            Plan updated = PLANNER.plan(existing.request(), store.pantry(household), today());
            if (!updated.equals(existing.result())) {
                store.savePlan(household, existing.request(), updated, today());
            }
        });
        invalidatePendingCart(member, workspace);
        store.audit(household, member.userId(), "PANTRY_UPDATED", item);
    }

    public Plan plan(Membership member) {
        UUID household = member.householdId();
        return store.plan(household, store.load(household).planId()).map(WorkspaceStore.SavedPlan::result).orElse(null);
    }

    public Plan previewPlan(Membership member, PlanRequest request) {
        return PLANNER.plan(request, pantry(member), today());
    }

    @Transactional
    public Plan generatePlan(Membership member, PlanRequest request) {
        UUID household = member.householdId();
        var workspace = store.lock(household);
        var plan = PLANNER.plan(request, store.pantry(household), today());
        invalidatePendingCart(member, workspace);
        store.savePlan(household, request, plan, today());
        return plan;
    }

    public Optimization optimize(Membership member, OptimizeRequest request) {
        return optimize(member.householdId(), store.load(member.householdId()).planId(), request);
    }

    private Optimization optimize(UUID household, UUID planId, OptimizeRequest request) {
        if (request.selections() != null) {
            if (request.needs() != null) {
                throw new IllegalArgumentException("Send either ingredient needs or product selections.");
            }
            return OPTIMIZER.priceSelections(request.selections(), request.budgetPaise());
        }
        List<Need> needs = request.needs();
        if (needs == null) {
            needs = store.plan(household, planId).map(existing -> existing.result().needs()).orElse(List.of());
        }
        return OPTIMIZER.optimize(needs, request.budgetPaise());
    }

    public Cart cart(Membership member) {
        return currentCart(member.householdId(), store.load(member.householdId()));
    }

    @Transactional
    public Cart review(Membership member, OptimizeRequest request) {
        UUID household = member.householdId();
        var workspace = store.lock(household);
        if (request.budgetPaise() <= DELIVERY_FEE_PAISE) {
            throw new IllegalArgumentException("The budget must cover the simulated delivery fee and at least one item.");
        }
        var subtotalRequest = new OptimizeRequest(request.budgetPaise() - DELIVERY_FEE_PAISE, request.needs(), request.selections());
        var pricing = optimize(household, workspace.planId(), subtotalRequest);
        if (pricing.items().isEmpty() || pricing.remainingPaise() < 0 || pricing.unfulfilled().stream().anyMatch(Need::mandatory)) {
            throw new IllegalArgumentException("The selected items and delivery fee must fit the budget and fulfill all mandatory ingredients.");
        }
        invalidatePendingCart(member, workspace);
        Cart cart = CartWorkflow.review(CartWorkflow.draft(Math.addExact(workspace.lastVersion(), 1)), pricing.items(),
            pricing.totalPaise(), DELIVERY_FEE_PAISE, clock.instant());
        UUID linkedPlan = request.needs() == null && request.selections() == null ? workspace.planId() : null;
        store.insertCart(household, cart, linkedPlan);
        auditCart(member, cart);
        return cart;
    }

    @Transactional
    public Cart approve(Membership member, ApprovalRequest request) {
        requireApprover(member);
        UUID household = member.householdId();
        Cart valid = currentCart(household, store.lock(household));
        Cart approved = CartWorkflow.approve(valid, request.version(), request.accepted(), clock.instant());
        store.recordApproval(household, member.userId(), approved);
        store.updateCart(household, approved);
        auditCart(member, approved);
        return approved;
    }

    @Transactional
    public Cart simulate(Membership member, SimulateRequest request) {
        requireApprover(member);
        UUID household = member.householdId();
        var workspace = store.lock(household);
        var previous = store.operation(household, request.idempotencyKey());
        if (previous.isPresent()) {
            Cart replay = previous.get();
            if (replay.version() != request.version()) {
                throw new IllegalStateException("That simulation key already belongs to a different cart version.");
            }
            requireQuoteOwner(member, replay);
            return replay;
        }
        Cart cart = currentCart(household, workspace);
        Cart confirmed = CartWorkflow.executeSimulation(cart, request.version(), clock.instant());
        requireQuoteOwner(member, confirmed);
        store.recordConfirmation(household, confirmed, request.idempotencyKey());
        auditCart(member, confirmed);
        return confirmed;
    }

    @Transactional
    public Cart cancel(Membership member) {
        requireApprover(member);
        UUID household = member.householdId();
        var workspace = store.lock(household);
        if (workspace.cartId() == null) throw new IllegalStateException("There is no quote to cancel.");
        Cart cancelled = CartWorkflow.cancel(currentCart(household, workspace));
        store.updateCart(household, cancelled);
        auditCart(member, cancelled);
        return cancelled;
    }

    private void invalidatePendingCart(Membership member, WorkspaceStore.Workspace workspace) {
        if (workspace.cartId() == null) return;
        UUID household = member.householdId();
        Cart previous = store.cart(household, workspace.cartId()).orElseThrow();
        Cart current = CartWorkflow.expire(previous, clock.instant());
        if (current.state() == CartState.REVIEW_REQUIRED || current.state() == CartState.APPROVED) {
            current = CartWorkflow.cancel(current);
        }
        if (current.state() != previous.state()) {
            store.updateCart(household, current);
            auditCart(member, current);
        }
    }

    private Cart currentCart(UUID household, WorkspaceStore.Workspace workspace) {
        return store.cart(household, workspace.cartId()).map(cart -> CartWorkflow.expire(cart, clock.instant()))
            .orElseGet(() -> new Cart(household.toString(), CartState.DRAFT, 1, List.of(), 0, 0, 0,
                "Simulated household delivery", null, null));
    }

    private void requireQuoteOwner(Membership member, Cart cart) {
        if (!store.approvedBy(member.householdId(), member.userId(), cart)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "The account that approved this exact quote must confirm it.");
        }
    }

    private static void requireApprover(Membership member) {
        if (!"OWNER".equals(member.role()) && !"MANAGER".equals(member.role())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only a household owner or manager may approve or confirm a simulated cart.");
        }
    }

    private void auditCart(Membership member, Cart cart) {
        store.audit(member.householdId(), member.userId(), "CART_" + cart.state().name(), UUID.fromString(cart.id()));
    }

    public Analytics analytics(Membership member) {
        UUID household = member.householdId();
        LocalDate current = WorkspaceStore.weekStart(today());
        Map<LocalDate, Long> totals = store.totals(household, current.minusWeeks(3)).stream()
            .collect(Collectors.toMap(WorkspaceStore.DatedSpending::week, WorkspaceStore.DatedSpending::amountPaise));
        var weeks = IntStream.rangeClosed(0, 3).mapToObj(index -> {
            LocalDate date = current.minusWeeks(3 - index);
            return new Spending(index == 3 ? "This week" : date.format(WEEK_LABEL), totals.getOrDefault(date, 0L));
        }).toList();
        return new Analytics(weeks, totals.getOrDefault(current, 0L), store.budget(household, today(), HOUSEHOLD_BUDGET_PAISE),
            store.countConfirmed(household), store.countMovements(household));
    }

    public List<WorkspaceModels.SpendingRecord> spending(Membership member) {
        return store.spending(member.householdId(), 100);
    }

    @Transactional
    public List<WorkspaceModels.SpendingRecord> addSpending(Membership member, WorkspaceModels.SpendingRequest request) {
        if (request.spentOn().isAfter(today()) || request.spentOn().isBefore(today().minusYears(10))) {
            throw new IllegalArgumentException("Enter a spending date within the last ten years.");
        }
        store.lock(member.householdId());
        store.insertSpending(member.householdId(), member.userId(), request);
        return spending(member);
    }

    public List<Notification> notifications(Membership member) {
        return PantryInsights.notifications(pantry(member), today());
    }

    public List<Forecast> forecast(Membership member) {
        LocalDate today = today();
        var pantry = pantry(member);
        return store.consumption(member.householdId(), today.minusDays(6)).stream().map(used -> {
            double perDay = used.amount() / 7.0;
            long stock = pantry.stream().filter(item -> item.unit() == used.unit()
                    && PackOptimizer.normalizedName(item.name()).equals(used.ingredient())
                    && (item.expiresOn() == null || !item.expiresOn().isBefore(today)))
                .mapToLong(Pantry::quantity).sum();
            return new Forecast(used.ingredient(), used.unit(), used.samples(), perDay, stock / perDay,
                used.samples() >= 5 ? "MEDIUM" : "LOW");
        }).toList();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> export(Membership member) {
        return Map.of("mode", "private-household", "dashboard", dashboard(member),
            "spending", store.spending(member.householdId(), 1000), "spendingLimit", 1000,
            "privateAssistantHistory", store.history(member.householdId(), member.userId(), clock.instant().minusSeconds(30L * 86400)));
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }
}
