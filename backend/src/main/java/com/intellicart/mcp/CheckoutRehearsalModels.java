package com.intellicart.mcp;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class CheckoutRehearsalModels {
    private CheckoutRehearsalModels() {}

    enum Provider {
        FOOD("food", "Swiggy Food", "get_food_cart", "place_food_order", "get_food_orders"),
        INSTAMART("instamart", "Swiggy Instamart", "get_cart", "checkout", "get_orders");

        final String id;
        final String source;
        final String cartTool;
        final String placeTool;
        final String historyTool;

        Provider(String id, String source, String cartTool, String placeTool, String historyTool) {
            this.id = id;
            this.source = source;
            this.cartTool = cartTool;
            this.placeTool = placeTool;
            this.historyTool = historyTool;
        }

        static Provider parse(String id) {
            for (Provider provider : values()) if (provider.id.equals(id)) return provider;
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select Food or Instamart for the checkout rehearsal.");
        }
    }

    enum Scenario { SUCCESS, PRICE_CHANGED, ADDRESS_CHANGED, PARTIAL, TIMEOUT_RECOVERABLE, TIMEOUT_UNKNOWN, CASH_UNAVAILABLE }
    enum State { OPEN, SUBMITTING, CONFIRMED, PARTIAL, UNKNOWN, REVIEW_REQUIRED, FAILED }
    enum OrderState { CONFIRMED, FAILED, UNKNOWN }

    record Status(boolean available, String mode, boolean livePlacementAvailable) {}
    record QuoteRequest(@NotNull String server, @NotNull Scenario scenario) {}
    record ConfirmRequest(@NotNull UUID quoteId, @NotNull UUID version, boolean confirmed, @NotNull UUID idempotencyKey) {}
    record ReconcileRequest(@NotNull UUID quoteId) {}
    record Item(String name, int quantity, String variant, String store, long linePaise) {}
    record Fee(String label, long amountPaise) {}
    record Quote(UUID quoteId, UUID version, String server, Scenario scenario, Instant expiresAt, String merchant,
                 String address, String paymentMethod, List<Item> items, List<Fee> fees, long totalPaise) {}
    record Order(String reference, String store, OrderState state) {}
    record Attempt(UUID quoteId, State state, String detail, List<Order> orders, boolean canReconcile, boolean simulated) {}

    // This includes identifiers that change eligibility without altering displayed labels.
    record Snapshot(String providerCartId, String providerAddressId, String paymentId, String merchant,
                    String address, List<Item> items, List<Fee> fees, List<String> itemIdentity,
                    List<String> stores, long totalPaise) {
        Quote quote(UUID id, UUID version, Provider provider, Scenario scenario, Instant deadline) {
            return new Quote(id, version, provider.id, scenario, deadline, merchant, address, "CASH", items, fees, totalPaise);
        }
    }
}
