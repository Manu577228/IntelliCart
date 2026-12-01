package com.intellicart.workspace;

import static com.intellicart.assistant.AssistantIntents.rupees;

import com.intellicart.assistant.AssistantIntents;
import com.intellicart.assistant.AssistantProvider;
import com.intellicart.demo.DemoModels.Notification;
import com.intellicart.household.HouseholdAccess.Membership;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;

@Service
@Profile("postgres")
class WorkspaceAssistant {
    static final Duration HISTORY_RETENTION = Duration.ofDays(30);
    private final WorkspaceService workspace;
    private final WorkspaceStore store;
    private final AssistantProvider model;
    private final Clock clock;
    private final TransactionTemplate transactions;

    WorkspaceAssistant(WorkspaceService workspace, WorkspaceStore store, AssistantProvider model,
            Clock clock, PlatformTransactionManager transactionManager) {
        this.workspace = workspace;
        this.store = store;
        this.model = model;
        this.clock = clock;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    boolean modelAvailable() {
        return model.name() != null;
    }

    String provider() {
        return model.name();
    }

    WorkspaceModels.AssistantReply respond(Membership member, WorkspaceModels.AssistantRequest request, boolean modelAllowed) {
        var classified = request.useModel() && modelAllowed ? model.extract(request.message()) : java.util.Optional.<AssistantIntents.Intent>empty();
        var intent = classified.map(decision -> AssistantIntents.enforceDeclaredConstraints(request.message(), decision))
            .orElseGet(() -> AssistantIntents.parse(request.message()));
        String mode = classified.isPresent() ? "model" : "rules";
        var reply = answer(member, intent, mode);
        if (request.saveHistory()) {
            transactions.executeWithoutResult(status -> {
                store.lock(member.householdId());
                store.saveHistory(member.householdId(), member.userId(), request.message().strip(), reply);
            });
        }
        return reply;
    }

    List<WorkspaceModels.AssistantHistory> history(Membership member) {
        return store.history(member.householdId(), member.userId(), clock.instant().minus(HISTORY_RETENTION)).reversed();
    }

    void clear(Membership member) {
        transactions.executeWithoutResult(status -> {
            store.lock(member.householdId());
            store.clearHistory(member.householdId(), member.userId());
        });
    }

    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT5M")
    void prune() {
        store.removeOldHistory(clock.instant().minus(HISTORY_RETENTION));
    }

    private WorkspaceModels.AssistantReply answer(Membership member, AssistantIntents.Intent intent, String mode) {
        String kind = intent.kind().name();
        if (intent.clarification() != null) {
            return new WorkspaceModels.AssistantReply(kind, intent.clarification(), null, true, mode);
        }
        return switch (intent.kind()) {
            case PANTRY_STATUS -> {
                var titles = workspace.notifications(member).stream().map(Notification::title).limit(4).toList();
                yield new WorkspaceModels.AssistantReply(kind, titles.isEmpty() ? "Your household pantry has no expiry or low-stock alerts."
                    : String.join(". ", titles) + ".", null, false, mode);
            }
            case CART_REVIEW -> new WorkspaceModels.AssistantReply(kind,
                "Open Cart review to inspect the simulated items, fees and delivery. Confirm the quote yourself.", null, false, mode);
            case MEAL_PLAN -> {
                boolean fromModel = "model".equals(mode);
                var plan = fromModel ? workspace.previewPlan(member, intent.plan()) : workspace.generatePlan(member, intent.plan());
                String summary = (fromModel ? "Previewed " : "Planned ") + plan.meals().size() + " meals for " + plan.servings()
                    + " at an estimated grocery cost of " + rupees(plan.estimatedCostPaise()) + ". " + plan.explanation();
                yield new WorkspaceModels.AssistantReply(kind, summary, plan, false, mode, fromModel ? intent.plan() : null);
            }
            case BUDGET_STATUS -> {
                var summary = workspace.analytics(member);
                yield new WorkspaceModels.AssistantReply(kind, "Your household recorded " + rupees(summary.spentPaise())
                    + " of its " + rupees(summary.budgetPaise()) + " budget this week.", null, false, mode);
            }
            case SHOPPING_LIST -> {
                var plan = workspace.plan(member);
                yield new WorkspaceModels.AssistantReply(kind, plan == null ? "Create a meal plan to build a pantry-aware shopping list."
                    : "The saved plan has " + plan.needs().size() + " ingredients to buy after pantry deductions.", plan, plan == null, mode);
            }
            case CLARIFY -> new WorkspaceModels.AssistantReply(kind, AssistantIntents.AVAILABLE_INTENTS, null, true, mode);
        };
    }

    @Configuration(proxyBeanMethods = false)
    @Profile("postgres")
    @EnableScheduling
    static class RetentionSchedule {}
}
