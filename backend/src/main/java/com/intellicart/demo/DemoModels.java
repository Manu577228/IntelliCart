package com.intellicart.demo;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class DemoModels {
    private DemoModels() {}

    public enum Unit { G, ML, EACH }
    public enum CartState {
        DRAFT, PLANNED, REVIEW_REQUIRED, APPROVED, EXECUTING, CONFIRMED,
        FAILED, EXPIRED, CANCELLED, UNKNOWN_OUTCOME
    }

    public record Pantry(
        String id, String name, int quantity, Unit unit, LocalDate expiresOn, int lowStockThreshold
    ) {}

    public record PantryRequest(
        @NotBlank @Size(max = 60) String name,
        @Min(0) @Max(20_000) int quantity,
        @NotNull Unit unit,
        LocalDate expiresOn,
        @Min(0) @Max(20_000) int lowStockThreshold
    ) {}

    public record StockAdjustment(@Min(-20_000) @Max(20_000) int delta) {}

    public record PlanRequest(
        @Min(1) @Max(7) int days,
        @Min(1) @Max(10) int servings,
        boolean vegetarian,
        @Size(max = 20) List<@NotBlank @Size(max = 32) String> excludedAllergens,
        @Min(5) @Max(120) int maxPrepMinutes,
        @Min(1) @Max(10_000_000) long budgetPaise
    ) {}

    public record Need(
        @NotBlank @Size(max = 60) String ingredient,
        @Min(1) @Max(20_000) int quantity,
        @NotNull Unit unit,
        boolean mandatory
    ) {}

    public record Meal(
        LocalDate day, String name, int prepMinutes, boolean vegetarian, List<Need> ingredients
    ) {}

    public record Plan(
        int days, int servings, List<Meal> meals, List<Need> needs, long estimatedCostPaise,
        long budgetPaise, boolean withinBudget, String explanation
    ) {}

    public record Pack(
        String id, String name, String ingredient, int quantity, Unit unit, long pricePaise, String category
    ) {}

    public record CartItem(
        String productId, String name, int quantity, int packQuantity, Unit unit, long unitPricePaise, long totalPaise
    ) {}

    public record Selection(@NotBlank @Size(max = 60) String productId, @Min(1) @Max(40) int quantity) {}

    public record OptimizeRequest(
        @Min(1) @Max(10_000_000) long budgetPaise,
        @Size(max = 25) List<@NotNull @Valid Need> needs,
        @Size(max = 25) List<@NotNull @Valid Selection> selections
    ) {}

    public record Optimization(
        List<CartItem> items, List<Need> unfulfilled, long totalPaise, long remainingPaise, String explanation
    ) {}

    public record Cart(
        String id, CartState state, int version, List<CartItem> items, long subtotalPaise,
        long deliveryFeePaise, long totalPaise, String deliveryLabel, Instant expiresAt, String confirmationId
    ) {}

    public record ApprovalRequest(@Min(1) int version, boolean accepted) {}

    public record SimulateRequest(
        @Min(1) int version,
        @NotBlank @Size(max = 96) @Pattern(regexp = "[a-zA-Z0-9_-]+") String idempotencyKey
    ) {}

    public record Analytics(
        List<Spending> weekly, long spentPaise, long budgetPaise, long confirmedCarts, long inventoryMovements
    ) {}

    public record Spending(String label, long spentPaise) {}

    public record Dashboard(
        String householdName, int memberCount, long budgetPaise, long spentPaise, int pantryCount,
        int expiringCount, int mealsPlanned, int shoppingCount, List<Pantry> pantry,
        Plan plan, Cart cart, Analytics analytics
    ) {}

    public record Restaurant(
        String id, String name, String cuisine, long pricePaise, int deliveryMinutes, String description
    ) {}

    public record Notification(String id, String title, String description, String severity) {}

    public record AssistantRequest(@NotBlank @Size(max = 400) String message) {}
    public record AssistantReply(String intent, String reply, Plan plan, boolean needsClarification) {}

    public record Member(
        @NotBlank @Size(max = 48) String name,
        @Min(1) @Max(1000) int weight,
        @Min(0) @Max(10_000_000) long paidPaise
    ) {}

    public record SplitRequest(
        @Min(1) @Max(10_000_000) long totalPaise,
        @NotNull @Size(min = 2, max = 20) List<@NotNull @Valid Member> members
    ) {}

    public record Share(String name, long owedPaise, long paidPaise) {}
    public record Settlement(String from, String to, long amountPaise) {}
    public record Split(List<Share> shares, List<Settlement> settlements) {}
    public record Forecast(String ingredient, Unit unit, int samples, double averagePerDay, Double daysRemaining, String confidence) {}
}
