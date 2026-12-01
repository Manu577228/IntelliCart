package com.intellicart.mcp;

import static com.intellicart.mcp.CheckoutRehearsalModels.*;
import static com.intellicart.mcp.SwiggyGateway.optionalString;
import static com.intellicart.mcp.SwiggyGateway.requiredArray;
import static com.intellicart.mcp.SwiggyGateway.requiredId;
import static com.intellicart.mcp.SwiggyGateway.requiredString;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.TextNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class CheckoutProviderContract {
    private static final long FOOD_CAP_PAISE = 100_000;
    private final CheckoutRehearsalWire wire;

    CheckoutProviderContract(CheckoutRehearsalWire wire) {
        this.wire = wire;
    }

    Snapshot read(Provider provider, Scenario scenario, UUID id, boolean refresh) {
        JsonNode addresses = read(provider, scenario, id, refresh, "get_addresses", Map.of()).path("addresses");
        if (requiredArray(addresses, 10).size() != 1) throw SwiggyFailure.malformed();
        String addressId = requiredId(addresses.get(0).path("id"));
        String address = requiredString(addresses.get(0).path("addressLine"), 500);
        Map<String, String> context = CheckoutFixtureWire.addressArgs(provider, addressId);
        JsonNode cart = read(provider, scenario, id, refresh, provider.cartTool, context);
        JsonNode payment = read(provider, scenario, id, refresh, "get_payment_options", context);
        String cash = cashPayment(payment);
        if (payment.hasNonNull("addressId")) exact(addressId, payment.path("addressId"));
        Snapshot snapshot = provider == Provider.FOOD ? food(cart, addressId, address, cash) : groceries(cart, addressId, address, cash);
        if (snapshot.totalPaise() <= 0 || money(payment.path("paymentAmount")) != snapshot.totalPaise()) {
            throw SwiggyFailure.malformed();
        }
        if (provider == Provider.FOOD && snapshot.totalPaise() > FOOD_CAP_PAISE) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "The Food cart exceeds the ₹1,000 Builders Club cap.");
        }
        return snapshot;
    }

    Attempt place(Provider provider, Scenario scenario, UUID id, Snapshot quote) {
        // Placement has one invocation. It is deliberately outside the discovery retry/refresh gateway.
        JsonNode result = payload(wire.call(provider, scenario, id, true, provider.placeTool,
                Map.of("addressId", quote.providerAddressId(), "paymentMethod", quote.paymentId())));
        if (provider == Provider.FOOD) {
            if (!"success".equals(result.path("normalizedStatus").textValue())
                    || !confirmed(result.path("status")) || money(result.path("totalAmount")) != quote.totalPaise()) {
                return unknown(id);
            }
            return result(id, State.CONFIRMED, "Food rehearsal confirmed.",
                    List.of(new Order(requiredId(result.path("orderId")), quote.merchant(), OrderState.CONFIRMED)));
        }
        exact(quote.paymentId(), result.path("paymentMethod"));
        if (result.hasNonNull("addressId")) exact(quote.providerAddressId(), result.path("addressId"));
        if (money(result.path("cartTotal")) != quote.totalPaise()) return unknown(id);
        if (result.has("orders")) return groceryBatch(id, quote, result);
        if (quote.stores().size() != 1 || !confirmed(result.path("status"))) return unknown(id);
        return result(id, State.CONFIRMED, "Instamart rehearsal confirmed.",
                List.of(new Order(requiredId(result.path("orderId")), quote.stores().getFirst(), OrderState.CONFIRMED)));
    }

    Attempt reconcile(Provider provider, Scenario scenario, UUID id, Snapshot quote, String expectedFixtureReference) {
        JsonNode result = read(provider, scenario, id, true, provider.historyTool,
                CheckoutFixtureWire.addressArgs(provider, quote.providerAddressId()));
        List<JsonNode> matched = new ArrayList<>();
        for (JsonNode entry : requiredArray(result.path("orders"), 20)) {
            if (expectedFixtureReference.equals(entry.path("orderId").textValue())) matched.add(entry);
        }
        if (matched.size() != 1 || quote.stores().size() != 1) return unknown(id);
        JsonNode found = matched.getFirst();
        String statusField = provider == Provider.FOOD ? "orderStatus" : "status";
        String totalField = provider == Provider.FOOD ? "orderTotal" : "totalAmount";
        if (!confirmed(found.path(statusField)) || money(found.path(totalField)) != quote.totalPaise()) return unknown(id);
        return result(id, State.CONFIRMED, "The simulated order was confirmed through a read-only history check.",
                List.of(new Order(expectedFixtureReference, quote.stores().getFirst(), OrderState.CONFIRMED)));
    }

    private static Snapshot food(JsonNode payload, String addressId, String address, String cash) {
        exact(addressId, payload.path("addressId"));
        JsonNode cart = payload.path("data");
        JsonNode restaurant = cart.path("restaurant");
        String merchant = requiredString(restaurant.path("name"), 240);
        List<Item> items = new ArrayList<>();
        List<String> identities = new ArrayList<>();
        for (JsonNode item : requiredArray(cart.path("items"), 100)) {
            requireStock(item.path("in_stock"));
            List<String> choices = new ArrayList<>();
            appendChoiceNames(choices, item.path("variants"));
            appendChoiceNames(choices, item.path("addons"));
            items.add(new Item(requiredString(item.path("name"), 240), quantity(item.path("quantity")),
                    String.join(", ", choices), merchant, money(item.path("total"))));
            identities.add(requiredId(restaurant.path("id")) + "/" + requiredId(item.path("menu_item_id"))
                    + "/" + canonicalized(item.path("variants")) + "/" + canonicalized(item.path("addons")));
        }
        JsonNode pricing = cart.path("pricing");
        JsonNode offers = cart.path("offers");
        List<Fee> fees = new ArrayList<>();
        fees.add(new Fee("Items subtotal", money(pricing.path("item_total"))));
        fees.add(new Fee("Delivery fee", money(pricing.path("delivery_charge"))));
        fees.add(new Fee("Taxes and charges", money(pricing.path("taxes_and_charges"))));
        if (offers.hasNonNull("coupon_discount")) fees.add(new Fee("Discount", -money(offers.path("coupon_discount"))));
        if (items.isEmpty()) throw unavailable("The checkout rehearsal cart is empty.");
        return new Snapshot(requiredId(cart.path("cart_id")), addressId, cash, merchant, address,
                List.copyOf(items), List.copyOf(fees), List.copyOf(identities), List.of(merchant), money(pricing.path("to_pay")));
    }

    private static Snapshot groceries(JsonNode cart, String addressId, String address, String cash) {
        exact(addressId, cart.path("selectedAddress"));
        exact(addressId, cart.path("selectedAddressDetails").path("id"));
        exact(address, cart.path("selectedAddressDetails").path("address"));
        List<Item> items = new ArrayList<>();
        List<String> identities = new ArrayList<>();
        var stores = new TreeSet<String>();
        for (JsonNode item : requiredArray(cart.path("items"), 100)) {
            requireStock(item.path("isInStockAndAvailable"));
            int quantity = quantity(item.path("quantity"));
            String store = requiredId(item.path("storeId"));
            stores.add(store);
            items.add(new Item(requiredString(item.path("itemName"), 240), quantity, optional(item.path("itemVariant"), 160),
                    store, money(item.path("discountedFinalPrice")) * quantity));
            identities.add(requiredId(item.path("spinId")) + "/" + requiredId(item.path("skuId")) + "/" + store);
        }
        if (cart.path("unserviceableItems").isArray() && !cart.path("unserviceableItems").isEmpty()) {
            throw unavailable("The checkout rehearsal cart contains unserviceable items.");
        }
        if (items.isEmpty()) throw unavailable("The checkout rehearsal cart is empty.");
        JsonNode bill = cart.path("billBreakdown");
        List<Fee> fees = new ArrayList<>();
        for (JsonNode fee : requiredArray(bill.path("lineItems"), 50)) {
            fees.add(new Fee(requiredString(fee.path("label"), 120), signedMoney(fee.path("value"))));
        }
        long total = money(bill.path("toPay").path("value"));
        if (total != money(cart.path("cartTotalAmount"))) throw SwiggyFailure.malformed();
        return new Snapshot(requiredId(cart.path("cartId")), addressId, cash, Provider.INSTAMART.source, address,
                List.copyOf(items), List.copyOf(fees), List.copyOf(identities), List.copyOf(stores), total);
    }

    private static Attempt groceryBatch(UUID id, Snapshot quote, JsonNode result) {
        JsonNode entries = requiredArray(result.path("orders"), 100);
        if (entries.size() != quote.stores().size() || entries.size() != result.path("orderCount").asInt(-1)) return unknown(id);
        int successful = 0;
        int failed = 0;
        List<Order> orders = new ArrayList<>();
        for (JsonNode item : entries) {
            String label = "Store result " + (orders.size() + 1);
            if (confirmed(item.path("status"))) {
                successful++;
                orders.add(new Order(requiredId(item.path("orderId")), label, OrderState.CONFIRMED));
            } else if ("FAILED".equals(item.path("status").textValue()) && !item.hasNonNull("orderId")) {
                failed++;
                orders.add(new Order("", label, OrderState.FAILED));
            } else {
                orders.add(new Order(optional(item.path("orderId"), 256), label, OrderState.UNKNOWN));
            }
        }
        if (successful != result.path("successCount").asInt(-1) || failed != result.path("failureCount").asInt(-1)) return unknown(id);
        if (successful == entries.size() && result.path("allSucceeded").asBoolean(false)) {
            return result(id, State.CONFIRMED, "All stores confirmed the Instamart rehearsal.", orders);
        }
        if (successful > 0) {
            return result(id, State.PARTIAL, "Only part of this rehearsal was confirmed. The cart was not replayed.", orders);
        }
        if (failed == entries.size()) {
            return result(id, State.FAILED, "Every store rejected this rehearsal.", orders);
        }
        return unknown(id);
    }

    private JsonNode read(Provider provider, Scenario scenario, UUID id, boolean refresh, String tool, Map<String, String> args) {
        return payload(wire.call(provider, scenario, id, refresh, tool, args));
    }

    private static JsonNode payload(JsonNode result) {
        if (result == null || result.path("isError").asBoolean(false)) throw SwiggyFailure.rejected();
        JsonNode payload = result.path("structuredContent");
        if (payload.path("success").isBoolean()) {
            if (!payload.path("success").asBoolean()) throw SwiggyFailure.rejected();
            payload = payload.path("data");
        }
        if (!payload.isObject()) throw SwiggyFailure.malformed();
        return payload;
    }

    private static String cashPayment(JsonNode payment) {
        JsonNode option = payment.path("cod");
        String value = option.path("id").textValue();
        if (!option.path("available").asBoolean(false) || (!"Cash".equals(value) && !"COD".equals(value))) {
            throw unavailable("Cash on delivery is unavailable for this checkout rehearsal.");
        }
        for (JsonNode method : requiredArray(payment.path("allMethods"), 100)) {
            if (value.equals(method.path("id").textValue()) && method.path("enabled").asBoolean(false)) return value;
        }
        throw unavailable("Cash on delivery is unavailable for this checkout rehearsal.");
    }

    private static void exact(String expected, JsonNode actual) {
        if (!expected.equals(actual.textValue())) throw SwiggyFailure.malformed();
    }

    private static void requireStock(JsonNode stock) {
        if (!stock.asBoolean(false)) throw unavailable("Review unavailable items before confirming the cart.");
    }

    private static int quantity(JsonNode value) {
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.asInt() < 1 || value.asInt() > 1_000) {
            throw SwiggyFailure.malformed();
        }
        return value.asInt();
    }

    private static long money(JsonNode value) {
        Long paise = value.isNumber() ? SwiggyCart.numericPaise(value) : SwiggyCart.displayPaise(value);
        if (paise == null) throw SwiggyFailure.malformed();
        return paise;
    }

    private static long signedMoney(JsonNode value) {
        String text = value.textValue();
        if (text != null && text.strip().startsWith("-")) return -money(TextNode.valueOf(text.strip().substring(1)));
        return money(value);
    }

    private static String optional(JsonNode value, int limit) {
        String clean = optionalString(value, limit);
        return clean == null ? "" : clean;
    }

    private static void appendChoiceNames(List<String> target, JsonNode choices) {
        if (choices.isMissingNode() || choices.isNull()) return;
        for (JsonNode choice : requiredArray(choices, 30)) target.add(requiredString(choice.path("name"), 160));
    }

    private static JsonNode canonicalized(JsonNode value) {
        if (value.isObject()) {
            var fields = new TreeMap<String, JsonNode>();
            value.fields().forEachRemaining(field -> fields.put(field.getKey(), canonicalized(field.getValue())));
            return JsonNodeFactory.instance.objectNode().setAll(fields);
        }
        if (value.isArray()) {
            var ordered = JsonNodeFactory.instance.arrayNode();
            value.forEach(item -> ordered.add(canonicalized(item)));
            return ordered;
        }
        return value;
    }

    private static boolean confirmed(JsonNode value) {
        String status = value.textValue();
        return status != null && switch (status.toUpperCase(Locale.ROOT)) {
            case "PLACED", "CONFIRMED" -> true;
            default -> false;
        };
    }

    static Attempt result(UUID id, State state, String detail, List<Order> orders) {
        return new Attempt(id, state, detail, List.copyOf(orders), state == State.UNKNOWN, true);
    }

    static Attempt unknown(UUID id) {
        return result(id, State.UNKNOWN, "The rehearsal outcome is unconfirmed. Check the fixture history before taking further action.", List.of());
    }

    private static ResponseStatusException unavailable(String message) {
        return new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, message);
    }
}
