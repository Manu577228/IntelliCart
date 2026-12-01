package com.intellicart.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import com.intellicart.demo.DemoModels.PlanRequest;
import java.util.List;
import org.junit.jupiter.api.Test;

class AssistantIntentsConstraintTest {
    @Test
    void useExplicitLimitsEvenWhenModelMissesThem() {
        var proposal = new AssistantIntents.Intent(AssistantIntents.Kind.MEAL_PLAN,
            new PlanRequest(5, 4, false, List.of(), 55, 200_000), null);
        var intent = AssistantIntents.enforceDeclaredConstraints(
            "Plan 3 days of vegetarian meals for 2 people within INR 1200.50, with 20 minutes prep. Avoid dairy, eggs and wheat.",
            proposal);
        assertThat(intent.plan()).isEqualTo(new PlanRequest(3, 2, true, List.of("dairy", "egg", "wheat"), 20, 120_050));
    }

    @Test
    void invalidExplicitBudgetDoesNotUseTheModelsHigherValue() {
        var proposal = new AssistantIntents.Intent(AssistantIntents.Kind.MEAL_PLAN,
            new PlanRequest(3, 2, true, List.of(), 30, 20_000), null);
        var intent = AssistantIntents.enforceDeclaredConstraints("Plan for 2 people, 3 days, under INR 0.", proposal);
        assertThat(intent.plan()).isNull();
        assertThat(intent.clarification()).isEqualTo(AssistantIntents.REQUEST_LIMITS);
    }

    @Test
    void ruleModeAccountsForVeganDietAndIndividualAllergy() {
        var intent = AssistantIntents.parse("Plan 3 days of vegan meals for 2 within INR 1200. Peanut allergy; gluten-free.");
        assertThat(intent.plan().vegetarian()).isTrue();
        assertThat(intent.plan().excludedAllergens()).contains("dairy", "egg", "peanuts", "gluten");
    }
}
