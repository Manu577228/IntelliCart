package com.intellicart.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class SwiggyGateway {
    private static final Logger LOG = LoggerFactory.getLogger(SwiggyGateway.class);
    private static final String PROTOCOL = "2025-11-25";
    private static final Set<String> SUPPORTED_PROTOCOLS = Set.of(PROTOCOL, "2025-06-18", "2025-03-26", "2024-11-05");
    private static final int MAX_LIST_PAGES = 10;
    private static final int MAX_SEARCH_RESULTS = 30;
    private static final String ADDRESS_TOOL = "get_addresses";
    private static final Map<String, ValueType> ADDRESS_FIELDS = Map.of("page", ValueType.INTEGER, "pageSize", ValueType.INTEGER);
    private static final Map<String, ValueType> SEARCH_FIELDS = Map.of("query", ValueType.STRING, "addressId", ValueType.STRING);
    private static final Map<String, ValueType> LOCATION_FIELDS = Map.of("latitude", ValueType.NUMBER, "longitude", ValueType.NUMBER);
    private static final Map<String, Map<String, ValueType>> TOOL_FIELDS = Map.ofEntries(
            Map.entry(ADDRESS_TOOL, ADDRESS_FIELDS),
            Map.entry("search_restaurants", SEARCH_FIELDS),
            Map.entry("search_products", SEARCH_FIELDS),
            Map.entry("get_food_cart", Map.of("addressId", ValueType.STRING)),
            Map.entry("get_cart", Map.of()),
            Map.entry("search_restaurants_dineout", withLocation(Map.of("query", ValueType.STRING))),
            Map.entry("get_restaurant_details", withLocation(Map.of("restaurantId", ValueType.STRING))),
            Map.entry("get_available_slots", withLocation(Map.of("restaurantId", ValueType.STRING, "date", ValueType.STRING))),
            Map.entry("discover_events", LOCATION_FIELDS),
            Map.entry("get_events_collection", withLocation(Map.of("collectionIdentifier", ValueType.STRING))),
            Map.entry("get_event_details", withLocation(Map.of("eventId", ValueType.STRING))),
            Map.entry("list_event_shows", withLocation(Map.of("eventId", ValueType.STRING, "venueId", ValueType.STRING))));
    private final SwiggyHttp http;
    private final SwiggyOAuth oauth;
    private final AtomicLong ids = new AtomicLong();

    enum Server {
        FOOD("/food", "Swiggy Food", "search_restaurants", Set.of(ADDRESS_TOOL, "search_restaurants", "get_food_cart")),
        INSTAMART("/im", "Instamart", "search_products", Set.of(ADDRESS_TOOL, "search_products", "get_cart")),
        DINEOUT("/dineout", "Swiggy Dineout", null,
                Set.of("search_restaurants_dineout", "get_restaurant_details", "get_available_slots")),
        SCENES("/scenes", "Swiggy Scenes", null,
                Set.of("discover_events", "get_events_collection", "get_event_details", "list_event_shows"));

        final String path;
        final String source;
        final String searchTool;
        private final Set<String> tools;

        Server(String path, String source, String searchTool, Set<String> tools) {
            this.path = path;
            this.source = source;
            this.searchTool = searchTool;
            this.tools = tools;
        }

        static Server parse(String value) {
            if ("food".equals(value)) return FOOD;
            if ("instamart".equals(value)) return INSTAMART;
            if ("dineout".equals(value)) return DINEOUT;
            if ("scenes".equals(value)) return SCENES;
            throw SwiggyFailure.invalid("Select Food, Instamart, Dineout or Scenes.");
        }

        static Server delivery(String value) {
            Server server = parse(value);
            if (server.searchTool == null) throw SwiggyFailure.invalid("Select Food or Instamart for delivery.");
            return server;
        }

        boolean allows(String tool) {
            return tools.contains(tool);
        }
    }

    record Address(String id, String label) {}
    record AddressPage(List<Address> addresses, boolean hasMore) {}
    record SearchItem(String id, String name, String detail, Boolean available) {}
    record SearchPage(List<SearchItem> items, String source) {}
    record Capabilities(List<String> tools, String source) {}

    private enum ValueType { STRING, INTEGER, NUMBER }

    private record ServerSession(String version, List<String> allowedTools, Set<String> addressIds,
                                 SwiggyDiscovery.Selections selections) {}

    @FunctionalInterface
    interface DiscoveryRead {
        JsonNode call(String name, Map<String, ?> arguments);
    }

    static final class Connection {
        SwiggyOAuth.Pending pending;
        SwiggyOAuth.Tokens tokens;
        String returnPath;
        Instant retryAt = Instant.EPOCH;
        private final Map<Server, ServerSession> servers = new EnumMap<>(Server.class);

        void clear() {
            pending = null;
            tokens = null;
            returnPath = null;
            servers.clear();
        }

        void checkBackoff() {
            Instant now = Instant.now();
            if (now.isBefore(retryAt)) throw SwiggyFailure.throttled(Duration.between(now, retryAt));
        }

        void recordBackoff(SwiggyFailure failure) {
            if (failure.retryAfter > 0) {
                retryAt = Instant.now().plusSeconds(Math.min(failure.retryAfter, 31_536_000));
            }
        }
    }

    SwiggyGateway(SwiggyHttp http, SwiggyOAuth oauth) {
        this.http = http;
        this.oauth = oauth;
    }

    Capabilities capabilities(Connection connection, Server server) {
        return withToken(connection, token -> new Capabilities(serverSession(connection, server, token).allowedTools(), server.source));
    }

    AddressPage addresses(Connection connection, Server server, int page) {
        return withToken(connection, token -> {
            ServerSession session = serverSession(connection, server, token);
            JsonNode data = call(server, session, token, ADDRESS_TOOL, Map.of("page", page, "pageSize", 10));
            JsonNode addresses = requiredArray(data.path("addresses"), 10);
            JsonNode hasMore = data.path("pagination").path("hasMore");
            if (!hasMore.isBoolean()) throw SwiggyFailure.malformed();
            List<Address> results = new ArrayList<>();
            for (JsonNode entry : addresses) {
                String id = requiredId(entry.path("id"));
                String label = requiredString(entry.path("addressLine"), 500);
                results.add(new Address(id, label));
            }
            if (session.addressIds().size() > 500) session.addressIds().clear();
            for (Address entry : results) session.addressIds().add(entry.id());
            return new AddressPage(List.copyOf(results), hasMore.booleanValue());
        });
    }

    SearchPage search(Connection connection, Server server, String query, String addressId) {
        return withToken(connection, token -> {
            ServerSession session = serverSession(connection, server, token);
            if (!session.addressIds().contains(addressId)) {
                throw SwiggyFailure.invalid("Choose one of the saved delivery addresses first.");
            }
            JsonNode data = call(server, session, token, server.searchTool, Map.of("query", query, "addressId", addressId));
            List<SearchItem> items = server == Server.FOOD ? restaurants(data) : products(data);
            return new SearchPage(List.copyOf(items), server.source);
        });
    }

    SwiggyCart.View cart(Connection connection, Server server, String addressId) {
        return withToken(connection, token -> {
            ServerSession session = serverSession(connection, server, token);
            if (server == Server.FOOD) {
                if (!session.addressIds().contains(addressId)) {
                    throw SwiggyFailure.invalid("Choose one of the saved delivery addresses first.");
                }
                JsonNode data = call(server, session, token, "get_food_cart", Map.of("addressId", addressId));
                return SwiggyCart.food(server.source, addressId, data);
            }
            JsonNode data = call(server, session, token, "get_cart", Map.of());
            return SwiggyCart.groceries(server.source, data);
        });
    }

    <T> T discover(Connection connection, Server server,
            BiFunction<SwiggyDiscovery.Selections, DiscoveryRead, T> operation) {
        return withToken(connection, token -> {
            ServerSession session = serverSession(connection, server, token);
            return operation.apply(session.selections(), (name, arguments) -> call(server, session, token, name, arguments));
        });
    }

    private <T> T withToken(Connection connection, Function<String, T> operation) {
        synchronized (connection) {
            if (connection.tokens == null) throw SwiggyFailure.auth();
            connection.checkBackoff();
            try {
                if (connection.tokens.expiresAt().isBefore(Instant.now().plusSeconds(60))) refresh(connection);
                try {
                    return operation.apply(connection.tokens.access());
                } catch (SwiggyFailure failure) {
                    if (!"swiggy_reconnect".equals(failure.code)) throw failure;
                    refresh(connection);
                    return operation.apply(connection.tokens.access());
                }
            } catch (SwiggyFailure failure) {
                if ("swiggy_revoked".equals(failure.code) || "swiggy_reconnect".equals(failure.code)) connection.clear();
                connection.recordBackoff(failure);
                throw failure;
            }
        }
    }

    private void refresh(Connection connection) {
        connection.tokens = oauth.refresh(connection.tokens);
    }

    private ServerSession serverSession(Connection connection, Server server, String token) {
        ServerSession existing = connection.servers.get(server);
        if (existing != null) return existing;

        JsonNode initialized = readRpc(server, token, null, "initialize", Map.of(
                "protocolVersion", PROTOCOL, "capabilities", Map.of(),
                "clientInfo", Map.of("name", "IntelliCart", "version", "0.1.0")));
        String version = initialized.path("protocolVersion").asText();
        if (!SUPPORTED_PROTOCOLS.contains(version) || !initialized.path("capabilities").path("tools").isObject()) {
            throw SwiggyFailure.malformed();
        }
        http.post(server.path, Map.of("jsonrpc", "2.0", "method", "notifications/initialized"),
                token, version, true, true);

        Set<String> allowedTools = new LinkedHashSet<>();
        Set<String> cursors = new HashSet<>();
        Map<String, String> params = Map.of();
        for (int page = 0; page < MAX_LIST_PAGES; page++) {
            JsonNode list = readRpc(server, token, version, "tools/list", params);
            for (JsonNode tool : requiredArray(list.path("tools"), 256)) {
                String name = tool.path("name").asText();
                JsonNode schema = tool.path("inputSchema");
                if (server.allows(name) && acceptsKnownContract(name, schema)) {
                    allowedTools.add(name);
                }
            }
            JsonNode next = list.path("nextCursor");
            if (next.isMissingNode() || next.isNull()) {
                ServerSession created = new ServerSession(version, List.copyOf(allowedTools), new HashSet<>(),
                        new SwiggyDiscovery.Selections());
                connection.servers.put(server, created);
                return created;
            }
            String cursor = requiredString(next, 2_048);
            if (!cursors.add(cursor)) throw SwiggyFailure.malformed();
            params = Map.of("cursor", cursor);
        }
        throw SwiggyFailure.malformed();
    }

    private JsonNode call(Server server, ServerSession session, String token, String name, Map<String, ?> arguments) {
        if (!server.allows(name) || !session.allowedTools().contains(name)) throw SwiggyFailure.unavailableTool();
        String correlationId = UUID.randomUUID().toString();
        long started = System.nanoTime();
        try {
            JsonNode result = readRpc(server, token, session.version(), "tools/call", Map.of("name", name, "arguments", arguments));
            JsonNode payload = toolPayload(server, result);
            LOG.info("Swiggy tool={} correlationId={} outcome=ok durationMs={}", name, correlationId, elapsedMillis(started));
            return payload;
        } catch (SwiggyFailure failure) {
            LOG.info("Swiggy tool={} correlationId={} outcome={} durationMs={}", name, correlationId, failure.code,
                    elapsedMillis(started));
            throw failure;
        }
    }

    private static long elapsedMillis(long started) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }

    private JsonNode toolPayload(Server server, JsonNode result) {
        if (result.path("isError").asBoolean(false)) throw SwiggyFailure.rejected();
        JsonNode payload = result.path("structuredContent");
        if (!payload.isObject() || payload.isEmpty()) {
            if (server != Server.DINEOUT && server != Server.SCENES) throw SwiggyFailure.malformed();
            JsonNode block = result.path("content").path(0);
            if (!"text".equals(block.path("type").asText()) || !block.path("text").isTextual()) {
                throw SwiggyFailure.malformed();
            }
            payload = http.readResultEnvelope(block.path("text").textValue());
            if (!payload.path("success").isBoolean()) throw SwiggyFailure.malformed();
        }
        if (payload.path("success").isBoolean() && !payload.path("success").booleanValue()) throw SwiggyFailure.rejected();
        if (payload.path("success").asBoolean(false)) payload = payload.path("data");
        if (!payload.isObject() || payload.isEmpty()) throw SwiggyFailure.malformed();
        return payload;
    }

    private static boolean acceptsKnownContract(String name, JsonNode schema) {
        JsonNode properties = schema.path("properties");
        if (!"object".equals(schema.path("type").asText()) || !properties.isObject()) return false;
        Map<String, ValueType> fields = TOOL_FIELDS.get(name);
        if (fields == null) return false;
        JsonNode required = schema.path("required");
        if (!required.isMissingNode() && !required.isArray()) return false;
        for (JsonNode field : required) {
            if (!field.isTextual() || !fields.containsKey(field.textValue())) return false;
        }
        return fields.entrySet().stream()
                .allMatch(field -> matchesType(properties.path(field.getKey()), field.getValue(), 0));
    }

    private static boolean matchesType(JsonNode schema, ValueType value, int depth) {
        if (depth > 4) return false;
        String type = schema.path("type").asText();
        if (value == ValueType.STRING && "string".equals(type)) return true;
        if (value == ValueType.INTEGER && ("integer".equals(type) || "number".equals(type))) return true;
        if (value == ValueType.NUMBER && "number".equals(type)) return true;
        for (JsonNode candidate : schema.path("anyOf")) {
            if (matchesType(candidate, value, depth + 1)) return true;
        }
        return false;
    }

    private static Map<String, ValueType> withLocation(Map<String, ValueType> fields) {
        var combined = new HashMap<>(LOCATION_FIELDS);
        combined.putAll(fields);
        return Map.copyOf(combined);
    }

    private JsonNode readRpc(Server server, String token, String version, String method, Map<String, ?> params) {
        try {
            return rpc(server, token, version, method, params);
        } catch (SwiggyFailure failure) {
            if (!"swiggy_unavailable".equals(failure.code)) throw failure;
            try {
                Thread.sleep(ThreadLocalRandom.current().nextLong(500, 651));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw failure;
            }
            return rpc(server, token, version, method, params);
        }
    }

    private JsonNode rpc(Server server, String token, String version, String method, Map<String, ?> params) {
        long id = ids.incrementAndGet();
        JsonNode response = http.post(server.path, Map.of("jsonrpc", "2.0", "id", id, "method", method, "params", params),
                token, version, true, false);
        JsonNode responseId = response.path("id");
        JsonNode error = response.path("error");
        boolean idMatches = responseId.isIntegralNumber() && responseId.canConvertToLong() && responseId.asLong() == id;
        boolean uncorrelatedError = responseId.isNull() && error.isObject();
        if (!"2.0".equals(response.path("jsonrpc").asText()) || (!idMatches && !uncorrelatedError)) {
            throw SwiggyFailure.malformed();
        }
        if (error.isObject()) {
            throw switch (error.path("code").asInt()) {
                case -32001 -> SwiggyFailure.auth();
                case -32000 -> SwiggyFailure.throttled(Duration.ofSeconds(5));
                case -32003 -> SwiggyFailure.forbidden();
                case -32603 -> SwiggyFailure.unavailable();
                default -> SwiggyFailure.rejected();
            };
        }
        JsonNode result = response.path("result");
        if (!result.isObject()) throw SwiggyFailure.malformed();
        return result;
    }

    private static List<SearchItem> restaurants(JsonNode data) {
        List<SearchItem> result = new ArrayList<>();
        JsonNode restaurants = requiredArray(data.path("restaurants"), 256);
        for (JsonNode entry : restaurants) {
            if (result.size() == MAX_SEARCH_RESULTS) break;
            String name = requiredString(entry.path("name"), 240);
            String id = entry.path("id").isTextual() ? requiredId(entry.path("id")) : null;
            String area = optionalString(entry.path("areaName"), 160);
            List<String> detail = new ArrayList<>();
            if (area != null) detail.add(area);
            String distance = plainDecimal(entry.path("distanceKm"), 4, 500);
            if (distance != null) detail.add(distance + " km");
            JsonNode minutes = entry.path("deliveryTimeMinutes");
            if (minutes.isIntegralNumber() && minutes.canConvertToInt() && minutes.asInt() >= 0) {
                detail.add(minutes.asInt() + " min");
            }
            result.add(new SearchItem(id, name, String.join(" · ", detail), null));
        }
        return result;
    }

    private static List<SearchItem> products(JsonNode data) {
        List<SearchItem> result = new ArrayList<>();
        JsonNode products = requiredArray(data.path("products"), 256);
        for (JsonNode entry : products) {
            if (result.size() == MAX_SEARCH_RESULTS) break;
            String id = requiredId(entry.path("productId"));
            String name = requiredString(entry.path("displayName"), 240);
            String brand = optionalString(entry.path("brand"), 120);
            JsonNode stock = entry.path("inStock");
            JsonNode availability = entry.path("isAvail");
            Boolean available = stock.isBoolean() && availability.isBoolean() ? stock.booleanValue() && availability.booleanValue() : null;
            result.add(new SearchItem(id, name, brand == null ? "" : brand, available));
        }
        return result;
    }

    static JsonNode requiredArray(JsonNode node, int max) {
        if (!node.isArray() || node.size() > max) throw SwiggyFailure.malformed();
        return node;
    }

    static String requiredString(JsonNode node, int max) {
        String value = optionalString(node, max);
        if (value == null) throw SwiggyFailure.malformed();
        return value;
    }

    static String requiredId(JsonNode node) {
        if (!node.isTextual()) throw SwiggyFailure.malformed();
        String value = node.textValue();
        if (value.isBlank() || value.length() > 256 || value.chars().anyMatch(Character::isISOControl)) {
            throw SwiggyFailure.malformed();
        }
        return value;
    }

    static String optionalString(JsonNode node, int max) {
        if (!node.isTextual()) return null;
        String value = node.textValue().strip();
        if (value.isBlank() || value.length() > max || value.chars().anyMatch(Character::isISOControl)) return null;
        return value;
    }

    static String plainDecimal(JsonNode node, int maxScale, long maximum) {
        if (!node.isNumber()) return null;
        BigDecimal value = node.decimalValue().stripTrailingZeros();
        if (value.scale() > maxScale || value.signum() < 0 || value.compareTo(BigDecimal.valueOf(maximum)) > 0) return null;
        return value.toPlainString();
    }
}
