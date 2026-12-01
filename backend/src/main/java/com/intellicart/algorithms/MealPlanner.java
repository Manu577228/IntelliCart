package com.intellicart.algorithms;

import com.intellicart.demo.DemoFixtures.Recipe;
import com.intellicart.demo.DemoModels.Meal;
import com.intellicart.demo.DemoModels.Need;
import com.intellicart.demo.DemoModels.Optimization;
import com.intellicart.demo.DemoModels.Pantry;
import com.intellicart.demo.DemoModels.Plan;
import com.intellicart.demo.DemoModels.PlanRequest;
import com.intellicart.demo.DemoModels.Unit;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public final class MealPlanner {
    private static final long ESTIMATE_CEILING = 10_000_000;
    private final List<Recipe> recipes;
    private final PackOptimizer optimizer;
    private final long delivery;

    public MealPlanner(List<Recipe> recipes, PackOptimizer optimizer, long delivery) {
        this.recipes = List.copyOf(recipes);
        this.optimizer = optimizer;
        this.delivery = delivery;
    }

    public Plan plan(PlanRequest request, List<Pantry> pantry, LocalDate start) {
        Set<String> excluded = request.excludedAllergens() == null ? Set.of() : request.excludedAllergens().stream()
            .map(PackOptimizer::normalizedName).map(MealPlanner::allergenAlias).collect(Collectors.toSet());
        var candidates = recipes.stream().filter(recipe -> (!request.vegetarian() || recipe.vegetarian())
            && recipe.minutes() <= request.maxPrepMinutes()
            && recipe.allergens().stream().noneMatch(excluded::contains)).toList();
        var sortedStock = pantry.stream().sorted(Comparator.comparing(Pantry::expiresOn,
            Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(Pantry::id)).toList();
        Map<String, Integer> stock = new LinkedHashMap<>();
        for (Pantry item : sortedStock) {
            stock.put(item.id(), item.quantity());
        }
        var meals = new ArrayList<Meal>();
        var usage = new HashMap<String, Integer>();
        Map<Ingredient, Integer> shortages = new LinkedHashMap<>();
        long estimate = 0;
        for (int offset = 0; offset < request.days(); offset++) {
            LocalDate day = start.plusDays(offset);
            Candidate best = null;
            for (Recipe recipe : candidates) {
                Candidate candidate = evaluate(recipe, recipe.ingredients().stream().map(need ->
                    new Need(need.ingredient(), need.quantity() * request.servings(), need.unit(), true)).toList(),
                    day, sortedStock, stock, shortages, usage.getOrDefault(recipe.name(), 0));
                if (candidate.estimate() <= request.budgetPaise() && (best == null || RANK.compare(candidate, best) < 0)) {
                    best = candidate;
                }
            }
            if (best == null) {
                break;
            }
            meals.add(new Meal(day, best.recipe().name(), best.recipe().minutes(), best.recipe().vegetarian(), best.ingredients()));
            stock = best.stock();
            shortages = best.shortages();
            estimate = best.estimate();
            usage.merge(best.recipe().name(), 1, Integer::sum);
        }
        boolean complete = meals.size() == request.days();
        String explanation = complete
            ? "Meals fit the simulated grocery budget. The planner uses eligible pantry lots by earliest expiry, then prices remaining ingredients."
            : "The planner found " + meals.size() + " of " + request.days() + " meals within the current limits. Try a longer preparation time or a larger budget.";
        return new Plan(request.days(), request.servings(), List.copyOf(meals), asNeeds(shortages), estimate,
            request.budgetPaise(), complete, explanation);
    }

    private Candidate evaluate(Recipe recipe, List<Need> ingredients, LocalDate day, List<Pantry> sortedStock,
                               Map<String, Integer> stock, Map<Ingredient, Integer> shortages, int repetitions) {
        var nextStock = new LinkedHashMap<>(stock);
        var nextShortages = new LinkedHashMap<>(shortages);
        int expiringIngredients = 0;
        for (Need need : ingredients) {
            int remaining = need.quantity();
            boolean usedExpiringLot = false;
            for (Pantry item : sortedStock) {
                if (remaining == 0) {
                    break;
                }
                if (!PackOptimizer.normalizedName(item.name()).equals(need.ingredient()) || item.unit() != need.unit()
                    || item.expiresOn() != null && item.expiresOn().isBefore(day)) {
                    continue;
                }
                int taken = Math.min(remaining, nextStock.get(item.id()));
                nextStock.put(item.id(), nextStock.get(item.id()) - taken);
                remaining -= taken;
                if (taken > 0 && item.expiresOn() != null && !item.expiresOn().isAfter(day.plusDays(3))) {
                    usedExpiringLot = true;
                }
            }
            if (usedExpiringLot) {
                expiringIngredients++;
            }
            if (remaining > 0) {
                nextShortages.merge(new Ingredient(need.ingredient(), need.unit()), remaining, Integer::sum);
            }
        }
        Optimization pricing = optimizer.optimize(asNeeds(nextShortages), ESTIMATE_CEILING);
        long estimate = pricing.unfulfilled().isEmpty()
            ? pricing.totalPaise() + (pricing.items().isEmpty() ? 0 : delivery)
            : Long.MAX_VALUE;
        return new Candidate(recipe, ingredients, nextStock, nextShortages, estimate, expiringIngredients, repetitions);
    }

    private static List<Need> asNeeds(Map<Ingredient, Integer> shortages) {
        return shortages.entrySet().stream()
            .map(entry -> new Need(entry.getKey().name(), entry.getValue(), entry.getKey().unit(), true)).toList();
    }

    private static String allergenAlias(String allergen) {
        return switch (allergen) {
            case "milk", "lactose" -> "dairy";
            case "eggs" -> "egg";
            default -> allergen;
        };
    }

    private static final Comparator<Candidate> RANK = Comparator.comparingInt(Candidate::repetitions)
        .thenComparing(Comparator.comparingInt(Candidate::expiringIngredients).reversed())
        .thenComparingLong(Candidate::estimate)
        .thenComparingInt(candidate -> candidate.recipe().minutes())
        .thenComparing(candidate -> candidate.recipe().name());

    private record Ingredient(String name, Unit unit) {}
    private record Candidate(Recipe recipe, List<Need> ingredients, Map<String, Integer> stock,
                             Map<Ingredient, Integer> shortages, long estimate, int expiringIngredients, int repetitions) {}
}
