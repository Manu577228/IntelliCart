package com.intellicart.mcp;

import static com.intellicart.mcp.CheckoutRehearsalModels.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
@Profile("postgres")
final class CheckoutFixtureWire implements CheckoutRehearsalWire {
    private final ObjectMapper json;
    private final JdbcClient sql;

    CheckoutFixtureWire(ObjectMapper json, JdbcClient sql) {
        this.json = json;
        this.sql = sql;
    }

    @Override
    public JsonNode call(Provider provider, Scenario scenario, UUID quoteId, boolean refresh, String tool,
                         Map<String, String> args) {
        String addressId = refresh && scenario == Scenario.ADDRESS_CHANGED ? "fixture-work" : "fixture-home";
        String address = "fixture-work".equals(addressId)
                ? "Suite 8, Fictional Studio, Bengaluru 560038"
                : "Flat 4, Example House, Fictional Lane, Bengaluru 560001";
        if ("get_addresses".equals(tool)) {
            requireArgs(args, Map.of());
            return data(Map.of("addresses", List.of(Map.of("id", addressId, "addressLine", address)),
                    "pagination", Map.of("page", 1, "pageSize", 10, "total", 1, "hasMore", false)));
        }
        if (provider.cartTool.equals(tool)) {
            requireArgs(args, addressArgs(provider, addressId));
            return provider == Provider.FOOD ? foodCart(scenario, quoteId, addressId, refresh)
                    : groceryCart(scenario, quoteId, addressId, address, refresh);
        }
        if ("get_payment_options".equals(tool)) {
            requireArgs(args, addressArgs(provider, addressId));
            boolean cash = scenario != Scenario.CASH_UNAVAILABLE;
            var methods = cash
                    ? List.of(Map.of("id", "Cash", "groupName", "Cash", "displayName", "Cash on delivery", "enabled", true))
                    : List.of(Map.of("id", "fixture-upi", "groupName", "UPI", "displayName", "UPI", "enabled", true));
            String total = money(provider == Provider.FOOD ? foodTotal(scenario, refresh) : groceryTotal(scenario, refresh));
            return data(Map.of("allMethods", methods, "cod", Map.of("available", cash, "id", "Cash",
                    "displayName", "Cash on delivery"), "paymentAmount", total, "addressId", addressId));
        }
        if (provider.placeTool.equals(tool)) {
            requireArgs(args, Map.of("addressId", addressId, "paymentMethod", "Cash"));
            return place(provider, scenario, quoteId, addressId);
        }
        if (provider.historyTool.equals(tool)) {
            requireArgs(args, addressArgs(provider, addressId));
            return history(provider, quoteId);
        }
        throw new IllegalArgumentException("The checkout fixture received an unrecognized tool.");
    }

    private JsonNode foodCart(Scenario scenario, UUID id, String addressId, boolean refresh) {
        var bowl = Map.of("menu_item_id", "fixture-menu-1", "name", "Paneer rice bowl", "quantity", 2,
                "in_stock", true, "subtotal", 440, "total", 440, "final_price", 440,
                "variants", List.of(Map.of("id", "fixture-size", "name", "Regular", "groupId", "fixture-group")));
        var side = Map.of("menu_item_id", "fixture-menu-2", "name", "Spiced corn", "quantity", 1, "in_stock", true,
                "subtotal", 120, "total", 120, "final_price", 120);
        int delivery = refresh && scenario == Scenario.PRICE_CHANGED ? 50 : 35;
        var cart = Map.of("cart_id", "fixture-cart-" + id, "restaurant", Map.of("id", "fixture-restaurant",
                "name", "Example Kitchen"), "items", List.of(bowl, side),
                "pricing", Map.of("item_total", 560, "delivery_charge", delivery, "taxes_and_charges", 30,
                        "to_pay", foodTotal(scenario, refresh)),
                "offers", Map.of("coupon_applied", "FIXTURE", "coupon_discount", 10));
        return data(Map.of("addressId", addressId, "data", cart, "availablePaymentMethods",
                List.of(scenario == Scenario.CASH_UNAVAILABLE ? "UPI" : "Cash")));
    }

    private JsonNode groceryCart(Scenario scenario, UUID id, String addressId, String address, boolean refresh) {
        var rice = Map.of("spinId", "fixture-spin-rice", "skuId", "fixture-sku-rice", "productId", "fixture-rice",
                "itemName", "Basmati rice", "itemVariant", "1 kg", "quantity", 1, "isInStockAndAvailable", true,
                "storeId", "Fixture market A", "discountedFinalPrice", 169);
        var curd = Map.of("spinId", "fixture-spin-curd", "skuId", "fixture-sku-curd", "productId", "fixture-curd",
                "itemName", "Plain curd", "itemVariant", "400 g", "quantity", 2, "isInStockAndAvailable", true,
                "storeId", scenario == Scenario.PARTIAL ? "Fixture market B" : "Fixture market A",
                "discountedFinalPrice", 52);
        int delivery = refresh && scenario == Scenario.PRICE_CHANGED ? 43 : 28;
        var bill = Map.of("lineItems", List.of(fee("Items subtotal", 273), fee("Delivery fee", delivery),
                fee("Taxes and fees", 12), fee("Discount", -15)),
                "toPay", fee("To pay", groceryTotal(scenario, refresh)));
        return data(Map.of("cartId", "fixture-cart-" + id, "selectedAddress", addressId,
                "selectedAddressDetails", Map.of("id", addressId, "address", address),
                "cartTotalAmount", money(groceryTotal(scenario, refresh)), "items", List.of(rice, curd),
                "billBreakdown", bill, "availablePaymentMethods", List.of(scenario == Scenario.CASH_UNAVAILABLE ? "UPI" : "Cash")));
    }

    private JsonNode place(Provider provider, Scenario scenario, UUID id, String addressId) {
        if (scenario == Scenario.TIMEOUT_UNKNOWN) throw new LostResponse();
        String orderId = orderReference(provider, id);
        Map<String, ?> response;
        if (provider == Provider.FOOD) {
            response = Map.of("orderId", orderId, "status", "CONFIRMED", "normalizedStatus", "success",
                    "totalAmount", foodTotal(scenario, false), "restaurantName", "Example Kitchen");
        } else if (scenario == Scenario.PARTIAL) {
            response = Map.of("orders", List.of(Map.of("orderId", orderId, "status", "PLACED"),
                            Map.of("status", "FAILED", "error", "Fixture store rejected the order")),
                    "orderCount", 2, "successCount", 1, "failureCount", 1, "allSucceeded", false,
                    "paymentMethod", "Cash", "cartTotal", groceryTotal(scenario, false));
        } else {
            response = Map.of("orderId", orderId, "status", "PLACED", "paymentMethod", "Cash", "addressId", addressId,
                    "cartTotal", groceryTotal(scenario, false));
        }
        JsonNode payload = data(response);
        sql.sql("INSERT INTO swiggy_checkout_fixture_receipts (rehearsal_id, payload) VALUES (:id, CAST(:payload AS jsonb))")
                .param("id", id).param("payload", payload.toString()).update();
        if (scenario == Scenario.TIMEOUT_RECOVERABLE) throw new LostResponse();
        return payload;
    }

    private JsonNode history(Provider provider, UUID id) {
        var receipt = sql.sql("SELECT payload::text FROM swiggy_checkout_fixture_receipts WHERE rehearsal_id = :id")
                .param("id", id).query(String.class).optional();
        if (receipt.isEmpty()) return data(Map.of("orders", List.of()));
        try {
            JsonNode response = json.readTree(receipt.get()).path("structuredContent");
            JsonNode idField = response.path("orderId");
            if (!idField.isTextual()) return data(Map.of("orders", List.of()));
            return provider == Provider.FOOD
                    ? data(Map.of("orders", List.of(Map.of("orderId", idField.asText(), "orderStatus", "CONFIRMED",
                            "orderTotal", money(response.path("totalAmount").asInt())))))
                    : data(Map.of("orders", List.of(Map.of("orderId", idField.asText(), "status", "PLACED",
                            "totalAmount", response.path("cartTotal").asInt(), "currentStatus", "PLACED"))));
        } catch (JsonProcessingException impossible) {
            throw new IllegalStateException("Invalid stored checkout fixture.", impossible);
        }
    }

    static String orderReference(Provider provider, UUID id) {
        return "SIM-" + provider.name() + "-" + id;
    }

    static Map<String, String> addressArgs(Provider provider, String id) {
        return provider == Provider.FOOD ? Map.of("addressId", id) : Map.of();
    }

    private static void requireArgs(Map<String, String> given, Map<String, String> expected) {
        if (!given.equals(expected)) throw new IllegalArgumentException("Checkout arguments did not match the fixture contract.");
    }

    private JsonNode data(Map<String, ?> value) {
        return json.valueToTree(Map.of("structuredContent", value));
    }

    private static Map<String, String> fee(String label, int rupees) {
        return Map.of("label", label, "value", money(rupees));
    }

    private static String money(int rupees) {
        return (rupees < 0 ? "-₹" : "₹") + BigDecimal.valueOf(Math.abs(rupees)).setScale(2).toPlainString();
    }

    private static int foodTotal(Scenario scenario, boolean refresh) {
        return 615 + (refresh && scenario == Scenario.PRICE_CHANGED ? 15 : 0);
    }

    private static int groceryTotal(Scenario scenario, boolean refresh) {
        return 298 + (refresh && scenario == Scenario.PRICE_CHANGED ? 15 : 0);
    }
}
