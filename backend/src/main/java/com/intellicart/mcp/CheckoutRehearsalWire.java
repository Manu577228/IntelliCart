package com.intellicart.mcp;

import static com.intellicart.mcp.CheckoutRehearsalModels.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;

interface CheckoutRehearsalWire {
    JsonNode call(Provider provider, Scenario scenario, UUID quoteId, boolean refresh, String tool, Map<String, String> args);

    final class LostResponse extends RuntimeException {
        LostResponse() {
            super("Checkout response is unavailable.");
        }
    }
}
