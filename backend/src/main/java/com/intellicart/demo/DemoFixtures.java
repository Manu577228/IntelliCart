package com.intellicart.demo;

import static com.intellicart.demo.DemoModels.Unit.EACH;
import static com.intellicart.demo.DemoModels.Unit.G;
import static com.intellicart.demo.DemoModels.Unit.ML;

import com.intellicart.demo.DemoModels.Need;
import com.intellicart.demo.DemoModels.Pack;
import com.intellicart.demo.DemoModels.Pantry;
import com.intellicart.demo.DemoModels.Restaurant;
import com.intellicart.demo.DemoModels.Unit;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

public final class DemoFixtures {
    private DemoFixtures() {}

    public static final long STARTING_SPEND_PAISE = 88_600;
    public static final long HOUSEHOLD_BUDGET_PAISE = 180_000;
    public static final long DELIVERY_FEE_PAISE = 2_500;

    public static final List<Pack> CATALOG = List.of(
        pack("rice-500", "Sona masoori rice", "rice", 500, G, 4200, "Grains"),
        pack("rice-1000", "Sona masoori rice", "rice", 1000, G, 7400, "Grains"),
        pack("chickpeas-250", "Kabuli chickpeas", "chickpeas", 250, G, 3600, "Grains"),
        pack("chickpeas-500", "Kabuli chickpeas", "chickpeas", 500, G, 6300, "Grains"),
        pack("lentils-250", "Red lentils", "red lentils", 250, G, 3800, "Grains"),
        pack("lentils-500", "Red lentils", "red lentils", 500, G, 6800, "Grains"),
        pack("oats-250", "Rolled oats", "oats", 250, G, 4900, "Grains"),
        pack("oats-500", "Rolled oats", "oats", 500, G, 8600, "Grains"),
        pack("spinach-250", "Baby spinach", "spinach", 250, G, 4500, "Produce"),
        pack("tomato-250", "Cherry tomatoes", "tomatoes", 250, G, 3200, "Produce"),
        pack("tomato-500", "Vine tomatoes", "tomatoes", 500, G, 5400, "Produce"),
        pack("carrot-250", "Orange carrots", "carrots", 250, G, 2600, "Produce"),
        pack("carrot-500", "Orange carrots", "carrots", 500, G, 4600, "Produce"),
        pack("mushrooms-200", "Button mushrooms", "mushrooms", 200, G, 5800, "Produce"),
        pack("cucumber-250", "English cucumber", "cucumber", 250, G, 2200, "Produce"),
        pack("paneer-200", "Fresh paneer", "paneer", 200, G, 7800, "Dairy"),
        pack("paneer-400", "Fresh paneer", "paneer", 400, G, 14200, "Dairy"),
        pack("yogurt-200", "Plain yogurt", "yogurt", 200, G, 3400, "Dairy"),
        pack("yogurt-400", "Plain yogurt", "yogurt", 400, G, 6000, "Dairy"),
        pack("milk-500", "Whole milk", "milk", 500, ML, 3200, "Dairy"),
        pack("milk-1000", "Whole milk", "milk", 1000, ML, 6000, "Dairy"),
        pack("eggs-6", "Free-range eggs", "eggs", 6, EACH, 7200, "Protein"),
        pack("eggs-12", "Free-range eggs", "eggs", 12, EACH, 13400, "Protein"),
        pack("chicken-250", "Chicken breast", "chicken", 250, G, 11600, "Protein"),
        pack("chicken-500", "Chicken breast", "chicken", 500, G, 20400, "Protein"),
        pack("olive-oil-250", "Olive oil", "olive oil", 250, ML, 14900, "Pantry"),
        pack("bread-1", "Sourdough loaf", "bread", 1, EACH, 12000, "Bakery")
    );

    public record Recipe(String name, int minutes, boolean vegetarian, Set<String> allergens, List<Need> ingredients) {}

    public static final List<Recipe> RECIPES = List.of(
        recipe("Lemon spinach rice", 25, true, Set.of(), need("rice", 75, G), need("spinach", 65, G),
            need("tomatoes", 40, G), need("olive oil", 5, ML)),
        recipe("Paneer tikka bowl", 30, true, Set.of("dairy"), need("paneer", 85, G), need("rice", 70, G),
            need("yogurt", 40, G), need("cucumber", 45, G)),
        recipe("Tomato lentil dal", 25, true, Set.of(), need("red lentils", 65, G), need("tomatoes", 70, G),
            need("rice", 55, G), need("olive oil", 5, ML)),
        recipe("Crispy chickpea salad", 22, true, Set.of(), need("chickpeas", 65, G), need("cucumber", 70, G),
            need("carrots", 50, G), need("olive oil", 5, ML)),
        recipe("Mushroom rice skillet", 25, true, Set.of(), need("mushrooms", 90, G), need("rice", 75, G),
            need("carrots", 45, G), need("olive oil", 7, ML)),
        recipe("Carrot and lentil soup", 35, true, Set.of(), need("carrots", 120, G),
            need("red lentils", 60, G), need("spinach", 30, G), need("olive oil", 6, ML)),
        recipe("Savory tomato oats", 15, true, Set.of("gluten", "wheat"), need("oats", 65, G),
            need("tomatoes", 70, G), need("carrots", 50, G), need("olive oil", 5, ML)),
        recipe("Chickpea and spinach curry", 30, true, Set.of(), need("chickpeas", 65, G),
            need("spinach", 60, G), need("tomatoes", 65, G), need("rice", 55, G)),
        recipe("Chicken and carrot tray bake", 40, false, Set.of(), need("chicken", 125, G),
            need("carrots", 100, G), need("olive oil", 7, ML), need("rice", 65, G)),
        recipe("Tomato and egg fried rice", 20, false, Set.of("egg", "eggs"), need("eggs", 2, EACH),
            need("rice", 85, G), need("tomatoes", 65, G), need("olive oil", 6, ML))
    );

    public static List<Pantry> pantry(LocalDate today) {
        return List.of(
            new Pantry("spinach", "Spinach", 180, G, today.plusDays(1), 80),
            new Pantry("tomatoes", "Tomatoes", 280, G, today.plusDays(2), 100),
            new Pantry("yogurt", "Yogurt", 150, G, today.plusDays(3), 60),
            new Pantry("mushrooms", "Mushrooms", 160, G, today.plusDays(5), 60),
            new Pantry("rice", "Rice", 550, G, today.plusDays(65), 250),
            new Pantry("chickpeas", "Chickpeas", 180, G, today.plusDays(55), 100),
            new Pantry("red-lentils", "Red lentils", 220, G, today.plusDays(52), 200),
            new Pantry("carrots", "Carrots", 350, G, today.plusDays(10), 80),
            new Pantry("cucumber", "Cucumber", 140, G, today.plusDays(6), 70),
            new Pantry("eggs", "Eggs", 4, EACH, today.plusDays(7), 4),
            new Pantry("oats", "Oats", 300, G, today.plusDays(35), 120),
            new Pantry("olive-oil", "Olive oil", 65, ML, today.plusDays(140), 80)
        );
    }

    public static final List<Restaurant> RESTAURANTS = List.of(
        new Restaurant("saffron-table", "The Saffron Table", "North Indian · Bowls", 32_900, 36, "Paneer bowls, tangy dal and flatbreads."),
        new Restaurant("green-spoon", "Green Spoon", "Salads · Vegetarian", 27_900, 29, "Chickpea salads and seasonal produce."),
        new Restaurant("tiffin-club", "Tiffin Club", "South Indian · Comfort food", 21_900, 32, "Rotating thali, lemon rice and lentils."),
        new Restaurant("pepper-kitchen", "Pepper Kitchen", "Grills · Indian", 38_900, 42, "Pepper chicken, rice plates and grilled sides.")
    );

    private static Pack pack(String id, String name, String ingredient, int quantity, Unit unit, long price, String category) {
        return new Pack(id, name, ingredient, quantity, unit, price, category);
    }

    private static Need need(String ingredient, int quantity, Unit unit) {
        return new Need(ingredient, quantity, unit, true);
    }

    private static Recipe recipe(String name, int minutes, boolean vegetarian, Set<String> allergens, Need... ingredients) {
        return new Recipe(name, minutes, vegetarian, allergens, List.of(ingredients));
    }
}
