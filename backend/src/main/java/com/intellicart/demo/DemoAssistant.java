package com.intellicart.demo;

import static com.intellicart.assistant.AssistantIntents.rupees;

import com.intellicart.assistant.AssistantIntents;
import com.intellicart.demo.DemoModels.AssistantReply;
import com.intellicart.demo.DemoModels.Plan;
import java.util.List;

final class DemoAssistant {
    private DemoAssistant() {}

    static AssistantReply answer(String request, DemoSession session) {
        var intent = AssistantIntents.parse(request);
        String kind = intent.kind().name();
        if (intent.clarification() != null) {
            return new AssistantReply(kind, intent.clarification(), null, true);
        }
        return switch (intent.kind()) {
            case PANTRY_STATUS -> {
                List<String> titles = session.notifications().stream().map(DemoModels.Notification::title).limit(4).toList();
                yield new AssistantReply(kind, titles.isEmpty() ? "The demo pantry has no expiry or low-stock alerts."
                    : String.join(". ", titles) + ".", null, false);
            }
            case CART_REVIEW -> new AssistantReply(kind, "Open Cart review to inspect the items and fees before any demo confirmation.", null, false);
            case MEAL_PLAN -> {
                Plan plan = session.plan(intent.plan());
                yield new AssistantReply(kind, "I planned " + plan.meals().size() + " meals for " + plan.servings()
                    + " at an estimated grocery cost of " + rupees(plan.estimatedCostPaise()) + ". " + plan.explanation(), plan, false);
            }
            case BUDGET_STATUS -> {
                var summary = session.analytics();
                yield new AssistantReply(kind, "This week the demo household has used " + rupees(summary.spentPaise())
                    + " of its " + rupees(summary.budgetPaise()) + " budget. Open Budget Optimizer to compare pack sizes.", null, false);
            }
            case SHOPPING_LIST -> {
                var plan = session.currentPlan();
                yield new AssistantReply(kind, "The current plan has " + plan.needs().size()
                    + " ingredients to buy after pantry deductions. Open Cart review to price the packs and delivery.", plan, false);
            }
            case CLARIFY -> new AssistantReply(kind, AssistantIntents.AVAILABLE_INTENTS, null, true);
        };
    }
}
