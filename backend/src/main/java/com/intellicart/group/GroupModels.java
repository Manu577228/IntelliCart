package com.intellicart.group;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

final class GroupModels {
    private GroupModels() {}

    record Name(@NotBlank @Size(max = 120) String name) {}

    record MemberView(UUID userId, String displayName) {}

    record Contribution(
        @NotNull UUID userId,
        @Min(1) @Max(1000) int weight,
        @Min(0) @Max(10_000_000) long paidPaise
    ) {}

    record ItemMember(@NotNull UUID userId, @Min(1) @Max(1000) int weight) {}

    record ExpenseItem(
        @NotBlank @Size(max = 120) String name,
        @Min(1) @Max(10_000_000) long amountPaise,
        @NotNull @Size(min = 1, max = 20) List<@NotNull @Valid ItemMember> members
    ) {}

    record SettlementRequest(
        @Min(1) @Max(10_000_000) long totalPaise,
        @NotNull @Size(min = 2, max = 20) List<@NotNull @Valid Contribution> members,
        @Min(0) @Max(10_000_000) Long subtotalPaise,
        @Min(0) @Max(10_000_000) Long taxPaise,
        @Min(0) @Max(10_000_000) Long deliveryPaise,
        @Min(0) @Max(10_000_000) Long discountPaise,
        @Size(min = 1, max = 30) List<@NotNull @Valid ExpenseItem> items
    ) {}

    record ShareView(UUID userId, String name, long owedPaise, long paidPaise, Long itemPaise,
                     Long taxPaise, Long deliveryPaise, Long discountPaise) {}

    record TransferView(UUID payerId, UUID payeeId, String from, String to, long amountPaise) {}

    record ItemMemberView(UUID userId, String name, int weight, long owedPaise) {}

    record ItemView(String name, long amountPaise, List<ItemMemberView> members) {}

    record SettlementView(long totalPaise, long subtotalPaise, long taxPaise, long deliveryPaise, long discountPaise,
                          List<ShareView> shares, List<TransferView> settlements, List<ItemView> items) {}

    record GroupPreference(UUID userId, String displayName, boolean vegetarian,
                           List<String> excludedAllergens, Integer maxPrepMinutes) {}

    record GroupView(UUID id, String name, Instant createdAt, List<MemberView> members,
                     SettlementView latestSettlement, List<GroupPreference> mealPreferences) {}
}
