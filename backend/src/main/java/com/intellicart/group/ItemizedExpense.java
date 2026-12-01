package com.intellicart.group;

import static com.intellicart.group.GroupModels.*;

import com.intellicart.algorithms.ExpenseSettlement;
import com.intellicart.demo.DemoModels.Share;
import com.intellicart.demo.DemoModels.Split;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class ItemizedExpense {
    private ItemizedExpense() {}

    static Result split(List<Contribution> members, List<ExpenseItem> items, long taxPaise,
                        long deliveryPaise, long discountPaise) {
        var costs = new HashMap<UUID, Long>();
        var itemRows = new ArrayList<Item>();
        var billWeights = members.stream().map(member -> new Weight(member.userId(), member.weight())).toList();
        var memberIds = billWeights.stream().map(Weight::userId).collect(Collectors.toSet());

        for (ExpenseItem item : items) {
            var weights = new LinkedHashMap<UUID, Integer>();
            for (ItemMember member : item.members()) {
                if (!memberIds.contains(member.userId()) || weights.putIfAbsent(member.userId(), member.weight()) != null) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "An expense item must use distinct members included in the bill.");
                }
            }
            Map<UUID, Long> portions = divide(item.amountPaise(), weights.entrySet().stream()
                .map(entry -> new Weight(entry.getKey(), entry.getValue())).toList());
            var shares = portions.entrySet().stream().map(portion -> new ItemShare(portion.getKey(),
                weights.get(portion.getKey()), portion.getValue())).toList();
            shares.forEach(share -> costs.merge(share.userId(), share.owedPaise(), Long::sum));
            itemRows.add(new Item(item.name().strip(), item.amountPaise(), shares));
        }

        Map<UUID, Long> taxes = divide(taxPaise, billWeights);
        Map<UUID, Long> fees = divide(deliveryPaise, billWeights);
        var grossWeights = members.stream().map(member -> {
            UUID id = member.userId();
            return new Weight(id, costs.getOrDefault(id, 0L) + taxes.get(id) + fees.get(id));
        }).filter(weight -> weight.units() > 0).toList();
        Map<UUID, Long> discounts = divide(discountPaise, grossWeights);

        var breakdowns = new HashMap<UUID, Breakdown>();
        List<Share> shares = members.stream().map(member -> {
            UUID id = member.userId();
            var cost = new Breakdown(costs.getOrDefault(id, 0L), taxes.get(id), fees.get(id), discounts.getOrDefault(id, 0L));
            breakdowns.put(id, cost);
            return new Share(id.toString(), cost.total(), member.paidPaise());
        }).toList();
        return new Result(new Split(shares, ExpenseSettlement.settleShares(shares)), Map.copyOf(breakdowns), List.copyOf(itemRows));
    }

    private static Map<UUID, Long> divide(long paise, List<Weight> weights) {
        long totalUnits = weights.stream().mapToLong(Weight::units).sum();
        long assigned = 0;
        var result = new LinkedHashMap<UUID, Long>();
        var ranks = new ArrayList<Remainder>();
        for (Weight weight : weights.stream().sorted(Comparator.comparing(Weight::userId)).toList()) {
            long numerator = paise * weight.units();
            long wholePaise = numerator / totalUnits;
            assigned += wholePaise;
            result.put(weight.userId(), wholePaise);
            ranks.add(new Remainder(weight.userId(), numerator % totalUnits));
        }
        ranks.sort(Comparator.comparingLong(Remainder::fraction).reversed().thenComparing(Remainder::userId));
        for (int index = 0; index < paise - assigned; index++) {
            result.merge(ranks.get(index).userId(), 1L, Long::sum);
        }
        return result;
    }

    record Breakdown(long item, long tax, long delivery, long discount) {
        long total() {
            return item + tax + delivery - discount;
        }
    }

    record ItemShare(UUID userId, int weight, long owedPaise) {}

    record Item(String name, long amountPaise, List<ItemShare> shares) {}

    record Result(Split split, Map<UUID, Breakdown> breakdowns, List<Item> items) {}

    private record Weight(UUID userId, long units) {}

    private record Remainder(UUID userId, long fraction) {}
}
