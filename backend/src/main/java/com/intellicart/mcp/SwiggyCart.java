package com.intellicart.mcp;

import static com.intellicart.mcp.SwiggyGateway.optionalString;
import static com.intellicart.mcp.SwiggyGateway.requiredArray;
import static com.intellicart.mcp.SwiggyGateway.requiredString;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

final class SwiggyCart {
    private static final BigDecimal MAX_RUPEES = BigDecimal.valueOf(99_999_999);

    private SwiggyCart() {}

    record Item(String name, int quantity, String variant, Boolean available) {}
    record View(String source, String merchant, List<Item> items, Long totalPaise) {}

    static View food(String source, String addressId, JsonNode payload) {
        if (!addressId.equals(payload.path("addressId").textValue())) throw SwiggyFailure.malformed();
        JsonNode cart = payload.path("data");
        List<Item> result = new ArrayList<>();
        for (JsonNode item : optionalItems(cart.path("items"))) {
            List<String> choices = new ArrayList<>();
            addChoiceNames(choices, item.path("variants"));
            addChoiceNames(choices, item.path("addons"));
            result.add(new Item(requiredString(item.path("name"), 240), quantity(item.path("quantity")),
                    String.join(", ", choices), bool(item.path("in_stock"))));
        }
        return new View(source, text(cart.path("restaurant").path("name"), 240), List.copyOf(result),
                numericPaise(cart.path("pricing").path("to_pay")));
    }

    static View groceries(String source, JsonNode cart) {
        JsonNode entries = cart.path("items");
        boolean absent = cart.path("cartAbsent").asBoolean(false);
        List<Item> result = new ArrayList<>();
        for (JsonNode item : absent ? List.<JsonNode>of() : requiredArray(entries, 150)) {
            result.add(new Item(requiredString(item.path("itemName"), 240), quantity(item.path("quantity")),
                    text(item.path("itemVariant"), 160), bool(item.path("isInStockAndAvailable"))));
        }
        JsonNode total = cart.path("billBreakdown").path("toPay").path("value");
        Long payable = displayPaise(total);
        if (payable == null) payable = displayPaise(cart.path("cartTotalAmount"));
        return new View(source, "", List.copyOf(result), absent ? null : payable);
    }

    private static void addChoiceNames(List<String> result, JsonNode entries) {
        if (entries.isArray()) {
            for (JsonNode entry : requiredArray(entries, 50)) {
                String name = optionalString(entry.path("name"), 160);
                if (name != null) result.add(name);
            }
        }
    }

    private static Iterable<JsonNode> optionalItems(JsonNode items) {
        return items.isMissingNode() || items.isNull() ? List.of() : requiredArray(items, 150);
    }

    private static String text(JsonNode value, int max) {
        String display = optionalString(value, max);
        return display == null ? "" : display;
    }

    private static Boolean bool(JsonNode value) {
        return value.isBoolean() ? value.booleanValue() : null;
    }

    private static int quantity(JsonNode value) {
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < 1) throw SwiggyFailure.malformed();
        return value.intValue();
    }

    static Long numericPaise(JsonNode node) {
        return node.isNumber() ? paise(node.decimalValue()) : null;
    }

    static Long displayPaise(JsonNode node) {
        if (!node.isTextual()) return null;
        String value = node.textValue().strip();
        if (value.length() > 24) return null;
        if (value.startsWith("₹")) value = value.substring(1).strip();
        if (!value.matches("(?:[0-9]{1,8}|[0-9]{1,3}(?:,[0-9]{3})+|[0-9]{1,3}(?:,[0-9]{2})*,[0-9]{3})(?:[.][0-9]{1,2})?")) {
            return null;
        }
        return paise(new BigDecimal(value.replace(",", "")));
    }

    private static Long paise(BigDecimal rupees) {
        BigDecimal amount = rupees.stripTrailingZeros();
        if (amount.scale() > 2 || amount.signum() < 0 || amount.compareTo(MAX_RUPEES) > 0) return null;
        return amount.movePointRight(2).longValueExact();
    }
}
