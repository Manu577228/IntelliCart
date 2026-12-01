package com.intellicart.algorithms;

import com.intellicart.demo.DemoModels.Member;
import com.intellicart.demo.DemoModels.Settlement;
import com.intellicart.demo.DemoModels.Share;
import com.intellicart.demo.DemoModels.Split;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;

public final class ExpenseSettlement {
    private ExpenseSettlement() {}

    public static Split calculate(long totalPaise, List<Member> members) {
        var names = new HashSet<String>();
        for (Member member : members) {
            if (!names.add(PackOptimizer.normalizedName(member.name()))) {
                throw new IllegalArgumentException("Each group member needs a distinct name.");
            }
        }
        if (members.stream().mapToLong(Member::paidPaise).sum() != totalPaise) {
            throw new IllegalArgumentException("Member payments must add up to the total expense.");
        }
        long weightSum = members.stream().mapToLong(Member::weight).sum();
        var allocations = new ArrayList<Allocation>();
        long assigned = 0;
        for (int index = 0; index < members.size(); index++) {
            Member member = members.get(index);
            long numerator = totalPaise * member.weight();
            long owed = numerator / weightSum;
            assigned += owed;
            allocations.add(new Allocation(index, member, owed, numerator % weightSum));
        }
        var ranked = allocations.stream().sorted(Comparator.comparing(Allocation::remainder).reversed()
            .thenComparingInt(Allocation::index)).toList();
        long[] extraPaise = new long[members.size()];
        for (int i = 0; i < totalPaise - assigned; i++) {
            extraPaise[ranked.get(i).index()] = 1;
        }
        var shares = allocations.stream().map(allocation -> new Share(allocation.member().name().strip(),
            allocation.owed() + extraPaise[allocation.index()], allocation.member().paidPaise())).toList();
        return new Split(shares, settleShares(shares));
    }

    public static List<Settlement> settleShares(List<Share> shares) {
        long totalDifference = shares.stream().mapToLong(share -> share.paidPaise() - share.owedPaise()).sum();
        if (totalDifference != 0) {
            throw new IllegalArgumentException("Member payments must add up to the total expense.");
        }
        var largestFirst = Comparator.comparingLong(Balance::paise).reversed().thenComparing(Balance::name);
        var debtors = new PriorityQueue<>(largestFirst);
        var creditors = new PriorityQueue<>(largestFirst);
        for (Share share : shares) {
            long difference = share.paidPaise() - share.owedPaise();
            if (difference < 0) {
                debtors.add(new Balance(share.name(), -difference));
            } else if (difference > 0) {
                creditors.add(new Balance(share.name(), difference));
            }
        }
        var payments = new ArrayList<Settlement>();
        while (!debtors.isEmpty() && !creditors.isEmpty()) {
            Balance debtor = debtors.remove();
            Balance creditor = creditors.remove();
            long paise = Math.min(debtor.paise(), creditor.paise());
            payments.add(new Settlement(debtor.name(), creditor.name(), paise));
            if (debtor.paise() > paise) {
                debtors.add(new Balance(debtor.name(), debtor.paise() - paise));
            }
            if (creditor.paise() > paise) {
                creditors.add(new Balance(creditor.name(), creditor.paise() - paise));
            }
        }
        return List.copyOf(payments);
    }

    private record Allocation(int index, Member member, long owed, long remainder) {}
    private record Balance(String name, long paise) {}
}
