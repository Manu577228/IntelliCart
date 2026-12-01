package com.intellicart.algorithms;

import com.intellicart.demo.DemoModels.CartItem;
import com.intellicart.demo.DemoModels.Need;
import com.intellicart.demo.DemoModels.Optimization;
import com.intellicart.demo.DemoModels.Pack;
import com.intellicart.demo.DemoModels.Selection;
import com.intellicart.demo.DemoModels.Unit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

public final class PackOptimizer {
    private static final long UNREACHABLE = Long.MAX_VALUE;
    private final List<Pack> catalog;
    private final Map<String, Pack> byId;

    public PackOptimizer(List<Pack> catalog) {
        this.catalog = catalog.stream().sorted(Comparator.comparing(Pack::id)).toList();
        this.byId = this.catalog.stream().collect(Collectors.toUnmodifiableMap(Pack::id, Function.identity()));
    }

    public Optimization optimize(List<Need> needs, long budget) {
        var combined = new LinkedHashMap<IngredientKey, Need>();
        for (Need need : needs) {
            String name = normalizedName(need.ingredient());
            var key = new IngredientKey(name, need.unit(), need.mandatory());
            combined.merge(key, new Need(name, need.quantity(), need.unit(), need.mandatory()),
                (previous, next) -> new Need(name, previous.quantity() + next.quantity(), need.unit(), need.mandatory()));
        }
        var items = new LinkedHashMap<String, CartItem>();
        var unfulfilled = new ArrayList<Need>();
        long total = 0;
        var ordered = combined.values().stream().sorted(Comparator.comparing(Need::mandatory).reversed()).toList();
        var surplus = new LinkedHashMap<IngredientKey, Integer>();
        for (Need need : ordered) {
            var key = new IngredientKey(need.ingredient(), need.unit(), false);
            int available = surplus.getOrDefault(key, 0);
            if (available >= need.quantity()) {
                surplus.put(key, available - need.quantity());
                continue;
            }
            int shortage = need.quantity() - available;
            Choice choice = cheapest(need.ingredient(), need.unit(), shortage);
            if (choice == null || choice.cost() > budget - total) {
                unfulfilled.add(new Need(need.ingredient(), shortage, need.unit(), need.mandatory()));
                surplus.put(key, 0);
                continue;
            }
            total += choice.cost();
            merge(items, choice.items());
            surplus.put(key, choice.quantity() - shortage);
        }
        return new Optimization(List.copyOf(items.values()), List.copyOf(unfulfilled), total, budget - total,
            "Minimum-cost packs per ingredient, then mandatory and optional needs in list order. Optional priority is heuristic. Prices are simulated.");
    }

    public Choice cheapest(String ingredient, Unit unit, int quantity) {
        if (quantity <= 0 || quantity > 20_000) {
            throw new IllegalArgumentException("Combined ingredient quantity must be 1–20,000 base units.");
        }
        var packs = catalog.stream().filter(pack -> pack.ingredient().equals(ingredient) && pack.unit() == unit).toList();
        if (packs.isEmpty()) {
            return null;
        }
        int limit = quantity + packs.stream().mapToInt(Pack::quantity).max().orElseThrow() - 1;
        long[] cost = new long[limit + 1];
        int[] previousPack = new int[limit + 1];
        Arrays.fill(cost, UNREACHABLE);
        cost[0] = 0;
        for (int amount = 1; amount <= limit; amount++) {
            for (int i = 0; i < packs.size(); i++) {
                var pack = packs.get(i);
                int previous = amount - pack.quantity();
                if (previous >= 0 && cost[previous] != UNREACHABLE && cost[previous] + pack.pricePaise() < cost[amount]) {
                    cost[amount] = cost[previous] + pack.pricePaise();
                    previousPack[amount] = i;
                }
            }
        }
        int best = quantity;
        for (int amount = quantity + 1; amount <= limit; amount++) {
            if (cost[amount] < cost[best]) {
                best = amount;
            }
        }
        int[] counts = new int[packs.size()];
        for (int amount = best; amount > 0;) {
            int index = previousPack[amount];
            counts[index]++;
            amount -= packs.get(index).quantity();
        }
        var items = new ArrayList<CartItem>();
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] > 0) {
                items.add(item(packs.get(i), counts[i]));
            }
        }
        return new Choice(cost[best], best, List.copyOf(items));
    }

    public Optimization priceSelections(List<Selection> selections, long budget) {
        var lines = new LinkedHashMap<String, CartItem>();
        for (Selection selection : selections) {
            Pack pack = byId.get(selection.productId());
            if (pack == null) {
                throw new IllegalArgumentException("A selected product is unavailable in the demo catalog.");
            }
            merge(lines, List.of(item(pack, selection.quantity())));
        }
        if (lines.values().stream().anyMatch(item -> item.quantity() > 40)) {
            throw new IllegalArgumentException("A product can have at most 40 packs per cart.");
        }
        long total = lines.values().stream().mapToLong(CartItem::totalPaise).sum();
        return new Optimization(List.copyOf(lines.values()), List.of(), total, budget - total,
            "Current synthetic catalog prices for selected packs.");
    }

    private void merge(Map<String, CartItem> lines, List<CartItem> items) {
        for (CartItem line : items) {
            lines.merge(line.productId(), line,
                (existing, incoming) -> item(byId.get(line.productId()), existing.quantity() + incoming.quantity()));
        }
    }

    private static CartItem item(Pack pack, int quantity) {
        return new CartItem(pack.id(), pack.name(), quantity, pack.quantity(), pack.unit(),
            pack.pricePaise(), pack.pricePaise() * quantity);
    }

    public static String normalizedName(String name) {
        return name.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    public record Choice(long cost, int quantity, List<CartItem> items) {}
    private record IngredientKey(String name, Unit unit, boolean mandatory) {}
}
