package com.intellicart.assistant;

import com.intellicart.demo.DemoModels.PlanRequest;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class AssistantIntents {
    private static final String NUMBER = "(\\d{1,2}|one|two|three|four|five|six|seven|eight|nine|ten)";
    private static final Pattern DAYS = Pattern.compile("\\b" + NUMBER + "\\s*[- ]?days?\\b");
    private static final Pattern SERVINGS = Pattern.compile("\\b(?:for|serves?|servings? of)\\s+" + NUMBER
        + "\\b(?!\\s*[- ]?(?:days?|weeks?|minutes?|hours?|rupees?)\\b)");
    private static final Pattern PREP = Pattern.compile("\\b(\\d{1,3})\\s*(?:minutes?|mins?)\\b");
    private static final Pattern BUDGET = Pattern.compile("(?:₹\\s*|rs\\.?\\s*|inr\\s*|(?:budget(?: of)?|under|within)\\s+)(\\d[\\d,]{0,8})(?:\\.(\\d{1,2})(?!\\d))?(?!\\d|,\\d|\\.\\d)");
    private static final Map<String, Integer> WORDS = Map.of("one", 1, "two", 2, "three", 3, "four", 4, "five", 5,
        "six", 6, "seven", 7, "eight", 8, "nine", 9, "ten", 10);

    private static final String ALLERGEN_NAME = "tree nuts?|shellfish|peanuts?|sesame|gluten|lactose|dairy|wheat|eggs?|milk|soya?|nuts?|fish";
    private static final Pattern ALLERGEN = Pattern.compile("\\b(?:" + ALLERGEN_NAME + ")\\b");
    private static final Pattern EXCLUSION_LIST = Pattern.compile(
        "\\b(?:allergic to|allergy to|intolerant to|exclude|avoid|without|no)\\s+((?:" + ALLERGEN_NAME + ")"
            + "(?:\\s*(?:,\\s*(?:and\\s+)?|and\\s+)(?:" + ALLERGEN_NAME + "))*)\\b");
    private static final Pattern EXCLUSION_SUFFIX = Pattern.compile(
        "\\b(" + ALLERGEN_NAME + ")(?:[- ]free|\\s+allergy)\\b");
    private static final Pattern VEGAN = Pattern.compile("\\bvegan\\b");
    private static final Pattern VEGETARIAN = Pattern.compile("\\bvegetarian\\b");
    private static final Pattern NON_VEG = Pattern.compile("\\bnon[- ]vegetarian\\b");
    private static final Map<String, String> ALLERGEN_ALIASES =
        Map.of("milk", "dairy", "lactose", "dairy", "eggs", "egg", "soya", "soy",
            "peanut", "peanuts", "nut", "nuts", "tree nut", "tree nuts");

    public static final String REQUEST_LIMITS = "Enter 1–7 days, 1–10 servings, a budget of ₹0.01–₹100,000 and a preparation time of 5–120 minutes.";
    public static final String MEAL_DETAILS = "Tell me the number of days (1–7), people (1–10) and budget in rupees. For example, plan seven days of meals for two within ₹2,000.";
    public static final String AVAILABLE_INTENTS = "I can plan meals, list missing ingredients, check pantry alerts or summarize this week's spending. Which would you like?";

    private AssistantIntents() {}

    public enum Kind { MEAL_PLAN, PANTRY_STATUS, BUDGET_STATUS, SHOPPING_LIST, CART_REVIEW, CLARIFY }
    public record Intent(Kind kind, PlanRequest plan, String clarification) {}

    public static Intent parse(String request) {
        String message = request.toLowerCase(Locale.ROOT);
        if (message.contains("expire") || message.contains("expiring") || message.contains("low stock")) {
            return new Intent(Kind.PANTRY_STATUS, null, null);
        }
        if (message.contains("order") && (message.contains("checkout") || message.contains("buy") || message.contains("place"))) {
            return new Intent(Kind.CART_REVIEW, null, null);
        }
        if (message.contains("meal") || message.contains("dinner") || message.contains("recipe") || message.contains("plan")) {
            return meal(message);
        }
        if (message.contains("budget") || message.contains("spend")) {
            return new Intent(Kind.BUDGET_STATUS, null, null);
        }
        if (message.contains("shopping") || message.contains("missing ingredients") || message.contains("buy")) {
            return new Intent(Kind.SHOPPING_LIST, null, null);
        }
        return new Intent(Kind.CLARIFY, null, AVAILABLE_INTENTS);
    }

    private static Intent meal(String message) {
        int days = number(DAYS, message, message.contains("week") ? 7 : 0);
        int servings = number(SERVINGS, message, 0);
        int preparation = number(PREP, message, 35);
        Matcher budget = BUDGET.matcher(message);
        if (days < 1 || days > 7 || servings < 1 || servings > 10 || !budget.find()) {
            return new Intent(Kind.MEAL_PLAN, null, MEAL_DETAILS);
        }
        long paise = budgetPaise(budget);
        if (!validPlan(days, servings, preparation, paise)) {
            return new Intent(Kind.MEAL_PLAN, null, REQUEST_LIMITS);
        }
        return new Intent(Kind.MEAL_PLAN,
            new PlanRequest(days, servings, !NON_VEG.matcher(message).find(),
                List.copyOf(exclusions(message)), preparation, paise), null);
    }

    public static Intent enforceDeclaredConstraints(String request, Intent intent) {
        if (intent.kind() != Kind.MEAL_PLAN || intent.plan() == null) return intent;
        var proposal = intent.plan();
        String message = request.toLowerCase(Locale.ROOT);
        int days = number(DAYS, message, proposal.days());
        int servings = number(SERVINGS, message, proposal.servings());
        int prep = number(PREP, message, proposal.maxPrepMinutes());
        Matcher budget = BUDGET.matcher(message);
        long paise = budget.find() ? budgetPaise(budget) : proposal.budgetPaise();
        if (!validPlan(days, servings, prep, paise)) return new Intent(Kind.MEAL_PLAN, null, REQUEST_LIMITS);
        boolean vegetarian = !NON_VEG.matcher(message).find()
            && (VEGETARIAN.matcher(message).find() || VEGAN.matcher(message).find() || proposal.vegetarian());
        var exclusions = exclusions(message);
        proposal.excludedAllergens().stream().map(value -> value.toLowerCase(Locale.ROOT)).limit(20)
            .forEach(value -> {
                if (exclusions.size() < 20) exclusions.add(ALLERGEN_ALIASES.getOrDefault(value, value));
            });
        return new Intent(Kind.MEAL_PLAN,
            new PlanRequest(days, servings, vegetarian, List.copyOf(exclusions), prep, paise), null);
    }

    private static Set<String> exclusions(String message) {
        var values = new LinkedHashSet<String>();
        Matcher lists = EXCLUSION_LIST.matcher(message);
        while (lists.find()) {
            Matcher names = ALLERGEN.matcher(lists.group(1));
            while (names.find()) values.add(ALLERGEN_ALIASES.getOrDefault(names.group(), names.group()));
        }
        Matcher suffixes = EXCLUSION_SUFFIX.matcher(message);
        while (suffixes.find()) values.add(ALLERGEN_ALIASES.getOrDefault(suffixes.group(1), suffixes.group(1)));
        if (VEGAN.matcher(message).find()) {
            values.add("dairy");
            values.add("egg");
        }
        return values;
    }

    private static boolean validPlan(int days, int servings, int prep, long paise) {
        return days >= 1 && days <= 7 && servings >= 1 && servings <= 10 && prep >= 5 && prep <= 120
            && paise >= 1 && paise <= 10_000_000;
    }

    private static long budgetPaise(Matcher budget) {
        long paise = Long.parseLong(budget.group(1).replace(",", "")) * 100;
        String fraction = budget.group(2);
        return fraction == null ? paise : paise + Integer.parseInt(fraction) * (fraction.length() == 1 ? 10 : 1);
    }

    private static int number(Pattern pattern, String message, int fallback) {
        Matcher match = pattern.matcher(message);
        if (!match.find()) return fallback;
        String value = match.group(1);
        Integer word = WORDS.get(value);
        return word == null ? Integer.parseInt(value) : word;
    }

    public static String rupees(long paise) {
        return "₹" + java.math.BigDecimal.valueOf(paise, 2).stripTrailingZeros().toPlainString();
    }
}
