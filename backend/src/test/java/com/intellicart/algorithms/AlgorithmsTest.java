package com.intellicart.algorithms;

import static com.intellicart.demo.DemoModels.Unit.G;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.intellicart.demo.DemoFixtures;
import com.intellicart.demo.DemoFixtures.Recipe;
import com.intellicart.demo.DemoModels.Member;
import com.intellicart.demo.DemoModels.Need;
import com.intellicart.demo.DemoModels.Pack;
import com.intellicart.demo.DemoModels.Pantry;
import com.intellicart.demo.DemoModels.PlanRequest;
import com.intellicart.demo.DemoModels.Settlement;
import com.intellicart.demo.DemoModels.Share;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class AlgorithmsTest {
    @Test
    void exactPackCostMatchesExhaustiveSearchForNonCanonicalSizes() {
        var optimizer = new PackOptimizer(List.of(
            new Pack("a", "A", "test", 3, G, 4, "test"),
            new Pack("b", "B", "test", 7, G, 8, "test"),
            new Pack("c", "C", "test", 11, G, 15, "test")));
        for (int target = 1; target <= 45; target++) {
            int required = target;
            long exact = IntStream.rangeClosed(0, 16).boxed()
                .flatMap(a -> IntStream.rangeClosed(0, 8).boxed().map(b -> new int[] {a, b}))
                .flatMapToLong(counts -> IntStream.rangeClosed(0, 5)
                    .filter(c -> counts[0] * 3 + counts[1] * 7 + c * 11 >= required)
                    .mapToLong(c -> counts[0] * 4L + counts[1] * 8L + c * 15L))
                .min().orElseThrow();
            assertThat(optimizer.cheapest("test", G, target).cost()).isEqualTo(exact);
        }
    }

    @Test
    void pricesMandatoryFirstAndUsesSparePacksWithoutExtraCost() {
        var optimizer = new PackOptimizer(DemoFixtures.CATALOG);
        var needs = List.of(new Need("carrots", 200, G, false), new Need("Tomatoes", 300, G, true),
            new Need("tomatoes", 100, G, false));
        var result = optimizer.optimize(needs, 5400);
        assertThat(result.totalPaise()).isEqualTo(5400);
        assertThat(result.remainingPaise()).isZero();
        assertThat(result.unfulfilled()).extracting(Need::ingredient).containsExactly("carrots");
    }

    @Test
    void mealPlannerIgnoresExpiredStockAndNeverSpendsAboveBudget() {
        LocalDate day = LocalDate.parse("2026-11-30");
        var rice = new Need("rice", 100, G, true);
        var recipe = new Recipe("Rice bowl", 10, true, Set.of(), List.of(rice));
        var planner = new MealPlanner(List.of(recipe), new PackOptimizer(DemoFixtures.CATALOG), 2500);
        var stock = List.of(new Pantry("expired", "Rice", 2000, G, day.minusDays(1), 0),
            new Pantry("today", "Rice", 100, G, day, 0));
        var complete = planner.plan(new PlanRequest(2, 1, true, List.of(), 20, 6700), stock, day);
        assertThat(complete.withinBudget()).isTrue();
        assertThat(complete.needs()).containsExactly(rice);
        assertThat(complete.estimatedCostPaise()).isEqualTo(6700);
        var partial = planner.plan(new PlanRequest(2, 1, true, List.of(), 20, 6699), stock, day);
        assertThat(partial.withinBudget()).isFalse();
        assertThat(partial.meals()).hasSize(1);
        assertThat(partial.estimatedCostPaise()).isZero();
    }

    @Test
    void mealPlannerAppliesDietAllergensAndPreparationLimits() {
        LocalDate today = LocalDate.parse("2026-11-30");
        var planner = new MealPlanner(DemoFixtures.RECIPES, new PackOptimizer(DemoFixtures.CATALOG), 2500);
        var plan = planner.plan(new PlanRequest(4, 2, true, List.of("milk", "gluten"), 25, 200_000),
            DemoFixtures.pantry(today), today);
        assertThat(plan.meals()).hasSize(4).allMatch(meal -> meal.vegetarian() && meal.prepMinutes() <= 25);
        assertThat(plan.meals()).noneMatch(meal -> meal.name().contains("oats") || meal.name().contains("Paneer"));
        assertThat(planner.plan(new PlanRequest(1, 1, true, List.of(), 8, 100_000), List.of(), today).meals()).isEmpty();
    }

    @Test
    void weightedSettlementKeepsEveryPaiseAndMakesBalancesZero() {
        var result = ExpenseSettlement.calculate(10_001,
            List.of(new Member("Nila", 1, 10_001), new Member("Ren", 2, 0), new Member("Avi", 1, 0)));
        assertThat(result.shares()).extracting(Share::owedPaise).containsExactly(2500L, 5001L, 2500L);
        assertThat(result.settlements()).containsExactly(new Settlement("Ren", "Nila", 5001), new Settlement("Avi", "Nila", 2500));
    }

    @Test
    void settlementRejectsMismatchedPaymentsAndAmbiguousMembers() {
        assertThatIllegalArgumentException().isThrownBy(() ->
            ExpenseSettlement.calculate(100, List.of(new Member("Nila", 1, 90), new Member("Ren", 1, 0))));
        assertThatIllegalArgumentException().isThrownBy(() ->
            ExpenseSettlement.calculate(100, List.of(new Member("Nila", 1, 100), new Member(" nila ", 1, 0))));
    }
}
