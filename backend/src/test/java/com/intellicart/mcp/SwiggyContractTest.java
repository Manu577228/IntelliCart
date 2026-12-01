package com.intellicart.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static com.intellicart.mcp.CheckoutRehearsalModels.Provider.FOOD;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import javax.net.ssl.SSLSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

class SwiggyContractTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final URI CALLBACK = URI.create("http://localhost:5173/api/integrations/swiggy/callback");
    private static final String ADDRESS_SCHEMA = """
            {"name":"get_addresses","inputSchema":{"type":"object","properties":{
                "page":{"type":"number"},"pageSize":{"type":"integer"}}}}
            """;
    private static final String PRODUCT_SCHEMA = """
            {"name":"search_products","inputSchema":{"type":"object","properties":{
                "query":{"type":"string"},"addressId":{"type":"string"}},"required":["query"]}}
            """;
    private static final String RESTAURANT_SCHEMA = PRODUCT_SCHEMA.replace("search_products", "search_restaurants");
    private static final String ADDRESS_PAYLOAD = """
            {"structuredContent":{"addresses":[{"id":"fixture-address","addressLine":"Fixture address",
                "phoneNumber":"omitted from client"}],"pagination":{"hasMore":false}}}
            """;
    private static final String PRODUCT_PAYLOAD = """
            {"structuredContent":{"products":[{"productId":"fixture-product","displayName":"Fixture rice",
                "brand":"Fixture Grocer","inStock":true,"isAvail":false}]}}
            """;

    private final List<Incoming> requests = new ArrayList<>();
    private Function<Incoming, StubResponse> replies;
    private SwiggyGateway gateway;
    private SwiggyOAuth oauth;

    @BeforeEach
    void setUp() {
        SwiggyHttp transport = new SwiggyHttp(URI.create("https://example.invalid"), this::exchange, MAPPER);
        oauth = new SwiggyOAuth(transport, CALLBACK);
        gateway = new SwiggyGateway(transport, oauth);
    }

    private CompletableFuture<HttpResponse<byte[]>> exchange(HttpRequest request) {
        try {
            Incoming received = decode(request);
            requests.add(received);
            return CompletableFuture.completedFuture(new FixtureHttpResponse(request, replies.apply(received)));
        } catch (Exception failure) {
            throw new AssertionError("Could not read fixture request", failure);
        }
    }

    @Test
    void oauthRegistersPublicClientBindsPkceToStateAndRotatesTokens() throws Exception {
        replies = request -> switch (request.path()) {
            case "/auth/register" -> json("{\"client_id\":\"fixture-client\"}");
            case "/auth/token" -> tokens("refresh_token".equals(request.body().path("grant_type").asText()) ? "rotated" : "first");
            case "/auth/logout" -> new StubResponse(204, "", Map.of());
            default -> throw new AssertionError(request.path());
        };

        SwiggyOAuth.Pending first = oauth.start();
        SwiggyOAuth.Pending second = oauth.start();
        assertThat(requests).hasSize(1);
        JsonNode registration = requests.getFirst().body();
        assertThat(registration.path("token_endpoint_auth_method").asText()).isEqualTo("none");
        assertThat(registration.path("redirect_uris").get(0).asText()).isEqualTo(CALLBACK.toString());

        var query = UriComponentsBuilder.fromUri(first.authorizationUrl()).build().getQueryParams();
        assertThat(first.authorizationUrl().getHost()).isEqualTo("mcp.swiggy.com");
        assertThat(first.authorizationUrl().getPath()).isEqualTo("/auth/authorize");
        String expectedChallenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(first.verifier().getBytes(StandardCharsets.US_ASCII)));
        assertThat(query.getFirst("code_challenge")).isEqualTo(expectedChallenge);
        assertThat(query.getFirst("code_challenge_method")).isEqualTo("S256");
        assertThat(UriUtils.decode(query.getFirst("scope"), StandardCharsets.UTF_8)).isEqualTo("mcp:tools");
        assertThat(SwiggyOAuth.matches(first, query.getFirst("state"))).isTrue();
        assertThat(SwiggyOAuth.matches(first, second.state())).isFalse();
        assertThat(SwiggyOAuth.matches(new SwiggyOAuth.Pending(first.state(), first.verifier(), Instant.EPOCH,
                first.authorizationUrl()), first.state())).isFalse();
        assertThat(first.toString()).doesNotContain(first.verifier(), first.state());

        SwiggyOAuth.Tokens issued = oauth.exchange(first, "fixture-code");
        assertThat(requests.get(1).body().path("code_verifier").asText()).isEqualTo(first.verifier());
        assertThat(requests.get(1).body().path("code").asText()).isEqualTo("fixture-code");
        SwiggyOAuth.Tokens rotated = oauth.refresh(issued);
        assertThat(requests.get(2).body().path("refresh_token").asText()).isEqualTo("fixture-refresh-first");
        assertThat(rotated.refresh()).isEqualTo("fixture-refresh-rotated");
        assertThat(rotated.toString()).doesNotContain(rotated.access(), rotated.refresh());
        oauth.revoke(rotated);
        assertThat(requests.get(3).header("Authorization")).isEqualTo("Bearer fixture-access-rotated");
    }

    @Test
    void discoversOnlyAllowedToolsAndProjectsStructuredInstamartData() {
        replies = this::standardReply;
        var connection = connection("first");

        assertThat(gateway.capabilities(connection, SwiggyGateway.Server.INSTAMART).tools())
                .containsExactly("get_addresses", "search_products");
        var addresses = gateway.addresses(connection, SwiggyGateway.Server.INSTAMART, 1);
        var found = gateway.search(connection, SwiggyGateway.Server.INSTAMART, "rice", "fixture-address");

        assertThat(addresses.addresses()).containsExactly(new SwiggyGateway.Address("fixture-address", "Fixture address"));
        assertThat(found.items()).containsExactly(new SwiggyGateway.SearchItem("fixture-product", "Fixture rice", "Fixture Grocer", false));
        assertThat(requests.stream().map(Incoming::method)).containsExactly(
                "initialize", "notifications/initialized", "tools/list", "tools/call", "tools/call");
        assertThat(requests).allMatch(request -> "/im".equals(request.path()));
        assertThat(requests).allMatch(request -> "application/json, text/event-stream".equals(request.header("Accept")));
        assertThat(requests).allMatch(request -> "Bearer fixture-access-first".equals(request.header("Authorization")));
        assertThat(requests.getLast().header("MCP-Protocol-Version")).isEqualTo("2025-11-25");
        assertThat(requests.getLast().body().path("params").path("arguments").path("addressId").asText()).isEqualTo("fixture-address");
    }

    @Test
    void nameAndDeliveryMetadataAreProjectedFromFoodWithoutInventingAvailability() {
        replies = request -> "search_restaurants".equals(request.tool())
                ? rpc(request, """
                   {"structuredContent":{"success":true,"data":{"restaurants":[{
                      "name":"Fixture Kitchen","areaName":"Fixture Zone","distanceKm":3.2,"deliveryTimeMinutes":23}],
                      "dishes":[],"query":"biryani"}}}
                   """)
                : standardReply(request);
        var connection = connection("first");

        gateway.addresses(connection, SwiggyGateway.Server.FOOD, 1);
        var search = gateway.search(connection, SwiggyGateway.Server.FOOD, "biryani", "fixture-address");

        assertThat(search.source()).isEqualTo("Swiggy Food");
        assertThat(search.items()).containsExactly(new SwiggyGateway.SearchItem(null, "Fixture Kitchen", "Fixture Zone · 3.2 km · 23 min", null));
        assertThat(requests).allMatch(request -> "/food".equals(request.path()));
    }

    @Test
    void requiresAnAddressFromTheSameUserSessionAndServer() {
        replies = this::standardReply;
        var first = connection("first");
        var second = connection("second");
        gateway.addresses(first, SwiggyGateway.Server.INSTAMART, 1);

        assertThatThrownBy(() -> gateway.search(second, SwiggyGateway.Server.INSTAMART, "rice", "fixture-address"))
                .isInstanceOfSatisfying(SwiggyFailure.class, error -> assertThat(error.status).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> gateway.search(first, SwiggyGateway.Server.FOOD, "rice", "fixture-address"))
                .isInstanceOfSatisfying(SwiggyFailure.class, error -> assertThat(error.status).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThat(requests.stream().map(Incoming::tool)).doesNotContain("search_products", "search_restaurants");
    }

    @Test
    void refusesAnIncompatibleDiscoveredToolSchema() {
        replies = request -> "tools/list".equals(request.method())
                ? rpc(request, "{\"tools\":[" + ADDRESS_SCHEMA + "," + PRODUCT_SCHEMA.replace("\"string\"", "\"number\"") + "]}")
                : standardReply(request);
        var connection = connection("first");
        gateway.addresses(connection, SwiggyGateway.Server.INSTAMART, 1);

        assertThatThrownBy(() -> gateway.search(connection, SwiggyGateway.Server.INSTAMART, "rice", "fixture-address"))
                .isInstanceOfSatisfying(SwiggyFailure.class, error -> assertThat(error.code).isEqualTo("swiggy_tool_unavailable"));
        assertThat(requests.stream().map(Incoming::tool)).doesNotContain("search_products");
    }

    @Test
    void refreshesOnceAndReusesNegotiatedSessionAfterAnAuthFailure() {
        replies = request -> {
            if ("/auth/token".equals(request.path())) return tokens("rotated");
            if ("search_products".equals(request.tool()) && request.header("Authorization").endsWith("-first")) {
                return json("{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32001,\"message\":\"fixture revoked\"}}");
            }
            return standardReply(request);
        };
        var connection = connection("first");
        gateway.addresses(connection, SwiggyGateway.Server.INSTAMART, 1);
        gateway.search(connection, SwiggyGateway.Server.INSTAMART, "rice", "fixture-address");

        assertThat(connection.tokens.access()).isEqualTo("fixture-access-rotated");
        assertThat(requests.stream().filter(request -> "/auth/token".equals(request.path()))).hasSize(1);
        assertThat(requests.stream().filter(request -> "initialize".equals(request.method()))).hasSize(1);
        assertThat(requests.stream().filter(request -> "search_products".equals(request.tool()))).hasSize(2);
    }

    @Test
    void honorsRetryAfterWithoutIssuingAnotherRequest() {
        replies = request -> "search_products".equals(request.tool())
                ? new StubResponse(429, "rate limited", Map.of("Retry-After", List.of("20")))
                : standardReply(request);
        var connection = connection("first");
        gateway.addresses(connection, SwiggyGateway.Server.INSTAMART, 1);

        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> gateway.search(connection, SwiggyGateway.Server.INSTAMART, "rice", "fixture-address"))
                    .isInstanceOfSatisfying(SwiggyFailure.class, error -> {
                        assertThat(error.status).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                        assertThat(error.retryAfter).isBetween(19L, 20L);
                    });
        }
        assertThat(requests.stream().filter(request -> "search_products".equals(request.tool()))).hasSize(1);
    }

    @Test
    void retriesTransientReadsOnceAndNeverReturnsRawToolErrors() {
        replies = request -> {
            if ("search_products".equals(request.tool())) {
                long attempts = requests.stream().filter(incoming -> "search_products".equals(incoming.tool())).count();
                if (attempts == 1) return new StubResponse(504, "", Map.of());
                return rpc(request, """
                        {"isError":true,"structuredContent":{"success":false,"error":{"message":"private upstream message"}}}
                        """);
            }
            return standardReply(request);
        };
        var connection = connection("first");
        gateway.addresses(connection, SwiggyGateway.Server.INSTAMART, 1);

        assertThatThrownBy(() -> gateway.search(connection, SwiggyGateway.Server.INSTAMART, "rice", "fixture-address"))
                .isInstanceOfSatisfying(SwiggyFailure.class, error -> {
                    assertThat(error.code).isEqualTo("swiggy_tool_rejected");
                    assertThat(error.getMessage()).doesNotContain("private upstream message");
                });
        assertThat(requests.stream().filter(request -> "search_products".equals(request.tool()))).hasSize(2);
    }

    @Test
    void localRoutesRejectDisabledConfigurationForeignOriginsAndMissingConsent() {
        var valid = new MockHttpServletRequest();
        valid.setServerName("localhost");
        valid.addHeader("Origin", "http://localhost:5173");
        var invalid = new MockHttpServletRequest();
        invalid.setServerName("localhost");
        invalid.addHeader("Origin", "https://outside.example");
        var nonLoopback = new MockHttpServletRequest();
        nonLoopback.setServerName("localhost");
        nonLoopback.setRemoteAddr("192.0.2.1");
        var local = new SwiggyController(MAPPER, true, "http://localhost:5173");
        var disabled = new SwiggyController(MAPPER, false, "http://localhost:5173");

        assertThat(disabled.status(valid).enabled()).isFalse();
        assertThat(local.status(valid).connected()).isFalse();
        assertThat(local.status(nonLoopback).enabled()).isFalse();
        assertThatThrownBy(() -> local.connect(invalid, null)).isInstanceOfSatisfying(SwiggyFailure.class,
                error -> assertThat(error.code).isEqualTo("swiggy_origin"));
        assertThatThrownBy(() -> local.connect(valid, new SwiggyController.ConnectRequest("https://outside.example")))
                .isInstanceOfSatisfying(SwiggyFailure.class, error -> assertThat(error.status).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> local.capabilities(valid, new SwiggyController.ServerRequest("food")))
                .isInstanceOfSatisfying(SwiggyFailure.class, error -> assertThat(error.status).isEqualTo(HttpStatus.UNAUTHORIZED));
        assertThat(local.callback(valid, "unrequested-code", "unrequested-state", null).getHeaders().getLocation())
                .isEqualTo(URI.create("/app/integration?swiggy=error"));
        assertThatThrownBy(() -> local.events(valid, new SwiggyController.EventDiscovery(12.97, 77.59)))
                .isInstanceOfSatisfying(SwiggyFailure.class, error -> assertThat(error.status).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void hostedOriginRequiresPersistentAccountsAndRejectsOtherOrigins() {
        assertThatThrownBy(() -> new SwiggyController(MAPPER, true, "https://intellicart-rho.vercel.app"))
                .isInstanceOf(IllegalStateException.class);
        for (String origin : List.of("https://outside.example", "https://intellicart-rho.vercel.app/",
                "https://intellicart-rho.vercel.app:443", "https://intellicart-rho.vercel.app?x=1",
                "https://user@intellicart-rho.vercel.app")) {
            assertThatThrownBy(() -> new SwiggyController(MAPPER, true, origin))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        var disabled = new SwiggyController(MAPPER, false, "https://intellicart-rho.vercel.app");
        assertThat(disabled.status(new MockHttpServletRequest()).enabled()).isFalse();
    }

    @Test
    void hostedRoutesRequireVerifiedAccountAndExactBrowserOrigin() {
        var guard = org.mockito.Mockito.mock(com.intellicart.identity.AccountSessionGuard.class);
        @SuppressWarnings("unchecked")
        org.springframework.beans.factory.ObjectProvider<com.intellicart.identity.AccountSessionGuard> provider =
                org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
        org.mockito.Mockito.when(provider.getIfAvailable()).thenReturn(guard);
        var hosted = new SwiggyController(MAPPER, true, "https://intellicart-rho.vercel.app", provider);
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.1");
        request.setServerName("intellicart-api.onrender.com");
        var session = request.getSession(true);
        assertThat(hosted.status(request).enabled()).isFalse();
        org.mockito.Mockito.when(guard.permitsHostedProvider(session)).thenReturn(true);
        assertThat(hosted.status(request).enabled()).isTrue();
        assertThatThrownBy(() -> hosted.connect(request, null))
                .isInstanceOfSatisfying(SwiggyFailure.class, error -> assertThat(error.code).isEqualTo("swiggy_origin"));
        request.addHeader("Origin", "https://intellicart-rho.vercel.app");
        assertThatThrownBy(() -> hosted.capabilities(request, new SwiggyController.ServerRequest("food")))
                .isInstanceOfSatisfying(SwiggyFailure.class, error -> assertThat(error.status).isEqualTo(HttpStatus.UNAUTHORIZED));
        assertThat(hosted.callback(request, "unrequested-code", "unrequested-state", null).getHeaders().getLocation())
                .isEqualTo(URI.create("/app/integration?swiggy=error"));
        assertThat(requests).isEmpty();
    }

    @Test
    void householdCallbackReturnsToAnInternalRouteOnlyWhenOAuthStateMatches() {
        var request = new MockHttpServletRequest();
        request.setServerName("localhost");
        var local = new SwiggyController(MAPPER, true, "http://localhost:5173");
        var connection = new SwiggyGateway.Connection();
        connection.pending = new SwiggyOAuth.Pending("fixture-state", "fixture-verifier", Instant.now().plusSeconds(500),
                URI.create("https://example.invalid"));
        connection.returnPath = "/home/integration";
        request.getSession(true).setAttribute(SwiggyController.class.getName() + ".connection", connection);

        assertThat(local.callback(request, null, "invalid-state", "access_denied").getHeaders().getLocation())
                .isEqualTo(URI.create("/app/integration?swiggy=error"));
        assertThat(local.callback(request, null, "fixture-state", "access_denied").getHeaders().getLocation())
                .isEqualTo(URI.create("/home/integration?swiggy=denied"));
        assertThat(local.callback(request, null, "fixture-state", "access_denied").getHeaders().getLocation())
                .isEqualTo(URI.create("/app/integration?swiggy=error"));
        assertThat(requests).isEmpty();
    }

    @Test
    void dineoutDetailsAndSlotsReuseTheSelectedRestaurantAndSearchLocation() {
        var location = new SwiggyDiscovery.Coordinates(12.9716, 77.5946);
        replies = request -> {
            if ("tools/list".equals(request.method())) {
                return toolList(request,
                        tool("search_restaurants_dineout", localized("query"), "query", "latitude", "longitude"),
                        tool("get_restaurant_details", localized("restaurantId"), "restaurantId"),
                        tool("get_available_slots", Map.of("restaurantId", "string", "date", "string",
                                "latitude", "number", "longitude", "number"), "restaurantId", "date"),
                        tool("book_table", Map.of()));
            }
            return switch (request.tool()) {
                case "search_restaurants_dineout" -> rpc(request, """
                        {"structuredContent":{"latitude":12.97,"longitude":77.59,"restaurants":[{"id":"rest_42","name":"Fixture Kitchen",
                            "cuisine":["Indian"],"locality":"Central","costForTwo":"₹800","rating":{"value":"4.3"}}]}}
                        """);
                case "get_restaurant_details" -> {
                    var fallback = MAPPER.createObjectNode();
                    fallback.putArray("content").addObject().put("type", "text").put("text", """
                            {"success":true,"data":{"statusCode":0,"data":{"restaurantId":"rest_42",
                                "restaurant":{"name":"Fixture Kitchen","cuisines":["Indian"],"locality":"Central",
                                    "address":"Fixture Street","costForTwo":"₹800","avgRating":4.3,"timings":"Lunch"},
                                "amenities":["Outdoor seating"]}}}
                            """);
                    yield rpc(request, fallback.toString());
                }
                case "get_available_slots" -> rpc(request, """
                        {"structuredContent":{"restaurantId":"rest_42","slots":[{"dateStr":"2026-12-01",
                            "displayTime":"7:00 PM","slotGroupName":"Dinner","availableInventory":3,"deals":[
                                {"title":"Free booking","isFree":true},{"title":"Tasting menu","bookingPrice":125.50}]}]}}
                        """);
                default -> standardReply(request);
            };
        };
        var browse = new SwiggyDiscovery(gateway);
        var connection = connection("first");
        var search = browse.restaurants(connection, "Indian", location);

        assertThat(search.source()).isEqualTo("Swiggy Dineout");
        String selection = search.items().getFirst().id();
        assertThat(selection).isNotEqualTo("rest_42");
        assertThat(gateway.capabilities(connection, SwiggyGateway.Server.DINEOUT).tools())
                .containsExactly("search_restaurants_dineout", "get_restaurant_details", "get_available_slots");
        assertThatThrownBy(() -> browse.restaurant(connection("second"), selection))
                .isInstanceOfSatisfying(SwiggyFailure.class, error -> assertThat(error.status).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThat(browse.restaurant(connection, selection).amenities()).containsExactly("Outdoor seating");
        assertThat(browse.slots(connection, selection, "2026-12-01").slots())
                .containsExactly(new SwiggyDiscovery.Slot("2026-12-01", "7:00 PM", "Dinner", true, List.of(
                        new SwiggyDiscovery.Offer("Free booking", "", true),
                        new SwiggyDiscovery.Offer("Tasting menu", "₹125.5", false))));

        assertThat(requests).allMatch(request -> "/dineout".equals(request.path()));
        assertThat(requests.stream().filter(request -> "get_restaurant_details".equals(request.tool())
                        || "get_available_slots".equals(request.tool())))
                .hasSize(2).allSatisfy(request -> {
                    assertThat(arguments(request).path("restaurantId").asText()).isEqualTo("rest_42");
                    assertThat(arguments(request).path("latitude").asDouble()).isEqualTo(12.97);
                    assertThat(arguments(request).path("longitude").asDouble()).isEqualTo(77.59);
                });
    }

    @Test
    void scenesShowsUseTheProviderVenueAndFormattedTimeFromTheSelectedEvent() {
        replies = request -> {
            if ("tools/list".equals(request.method())) {
                return toolList(request,
                        tool("discover_events", Map.of("latitude", "number", "longitude", "number")),
                        tool("get_events_collection", localized("collectionIdentifier"), "collectionIdentifier"),
                        tool("get_event_details", localized("eventId"), "eventId"),
                        tool("list_event_shows", Map.of("eventId", "string", "venueId", "string",
                                "latitude", "number", "longitude", "number"), "eventId"),
                        tool("create_event_cart", Map.of()));
            }
            return switch (request.tool()) {
                case "discover_events" -> rpc(request, """
                        {"structuredContent":{"events":[], "collectionChips":[{"collectionIdentifier":"1042","label":"Music"}]}}
                        """);
                case "get_events_collection" -> rpc(request, """
                        {"structuredContent":{"events":[{"eventId":"event_42","eventName":"Fixture Concert",
                            "venueName":"Fixture Hall","area":"Central","date":"Tuesday","price":"₹500"}]}}
                        """);
                case "get_event_details" -> rpc(request, """
                        {"structuredContent":{"eventId":"event_42","eventName":"Fixture Concert","venueId":"venue_8",
                            "venueName":"Fixture Hall","upcomingDate":"Tuesday","price":"₹500"}}
                        """);
                case "list_event_shows" -> rpc(request, """
                        {"structuredContent":{"eventShowListing":{"dateGroupedEventShow":[{"date":"Tuesday","eventShow":[
                            {"show_time_ist":"Tue, 1 Dec, 7:30 pm","availableSeats":3,"tickets":[{"ticketTitle":"General"}]},
                            {"timeRange":{"startTime":"2026-12-01T18:30"}}]}]}}}
                        """);
                default -> standardReply(request);
            };
        };
        var browse = new SwiggyDiscovery(gateway);
        var connection = connection("first");
        var city = new SwiggyDiscovery.Coordinates(19.076, 72.8777);

        var page = browse.events(connection, city);
        String collection = page.collections().getFirst().id();
        assertThat(collection).isNotEqualTo("1042");
        assertThat(page.source()).isEqualTo("Swiggy Scenes");
        var selected = browse.collection(connection, collection).events().getFirst();
        assertThat(arguments(requests.getLast()).path("collectionIdentifier").asText()).isEqualTo("1042");
        assertThatThrownBy(() -> browse.shows(connection, selected.id()))
                .isInstanceOfSatisfying(SwiggyFailure.class, error -> assertThat(error.status).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThat(requests.stream().map(Incoming::tool)).doesNotContain("list_event_shows", "create_event_cart");
        assertThat(browse.event(connection, selected.id()).name()).isEqualTo("Fixture Concert");
        assertThat(browse.shows(connection, selected.id()).shows()).containsExactly(
                new SwiggyDiscovery.Show("Tue, 1 Dec, 7:30 pm", 3, List.of("General")));

        assertThat(requests).allMatch(request -> "/scenes".equals(request.path()));
        JsonNode context = arguments(requests.getLast());
        assertThat(context.path("eventId").asText()).isEqualTo("event_42");
        assertThat(context.path("venueId").asText()).isEqualTo("venue_8");
        assertThat(context.path("latitude").asDouble()).isEqualTo(19.076);
        assertThat(context.path("longitude").asDouble()).isEqualTo(72.8777);
    }

    @Test
    void cartInspectionProjectsOnlyTheCurrentUsersItemsAndExactPaise() {
        replies = request -> {
            if ("tools/list".equals(request.method())) {
                return "/food".equals(request.path())
                        ? toolList(request, ADDRESS_SCHEMA, tool("get_food_cart", Map.of("addressId", "string"), "addressId"))
                        : toolList(request, tool("get_cart", Map.of()), tool("checkout", Map.of()));
            }
            return switch (request.tool()) {
                case "get_food_cart" -> rpc(request, """
                        {"structuredContent":{"addressId":"fixture-address","data":{"cart_id":"do-not-expose",
                            "restaurant":{"name":"Fixture Kitchen"},
                            "items":[{"name":"Fixture Meal","quantity":2,"variants":[{"name":"Large"}]}],
                            "pricing":{"to_pay":320.50}}}}
                        """);
                case "get_cart" -> rpc(request, """
                        {"structuredContent":{"selectedAddressDetails":{"mobile":"do-not-expose"},
                            "items":[{"itemName":"Fixture Rice","itemVariant":"1kg","quantity":1,"isInStockAndAvailable":true}],
                            "billBreakdown":{"toPay":{"value":"₹1,234.56"}}}}
                        """);
                default -> standardReply(request);
            };
        };
        var connection = connection("first");
        assertThatThrownBy(() -> gateway.cart(connection, SwiggyGateway.Server.FOOD, "fixture-address"))
                .isInstanceOfSatisfying(SwiggyFailure.class, error -> assertThat(error.status).isEqualTo(HttpStatus.BAD_REQUEST));
        gateway.addresses(connection, SwiggyGateway.Server.FOOD, 1);
        var food = gateway.cart(connection, SwiggyGateway.Server.FOOD, "fixture-address");
        var groceries = gateway.cart(connection, SwiggyGateway.Server.INSTAMART, null);

        assertThat(food.totalPaise()).isEqualTo(32_050);
        assertThat(food.items()).containsExactly(new SwiggyCart.Item("Fixture Meal", 2, "Large", null));
        assertThat(groceries.totalPaise()).isEqualTo(123_456);
        assertThat(groceries.items()).containsExactly(new SwiggyCart.Item("Fixture Rice", 1, "1kg", true));
        assertThat(MAPPER.valueToTree(groceries).toString()).doesNotContain("do-not-expose");
        assertThat(requests.stream().map(Incoming::tool)).doesNotContain("checkout", "place_food_order");
    }

    @Test
    void checkoutPlacementDoesNotRefreshOrReplayAfterAnAuthenticationFailure() {
        var invoked = new ArrayList<String>();
        var quoteId = UUID.randomUUID();
        var contract = new CheckoutProviderContract((provider, scenario, id, refresh, tool, args) -> {
            invoked.add(tool);
            assertThat(provider).isEqualTo(FOOD);
            assertThat(id).isEqualTo(quoteId);
            assertThat(args).containsExactlyInAnyOrderEntriesOf(Map.of("addressId", "fixture-home", "paymentMethod", "Cash"));
            throw SwiggyFailure.auth();
        });
        assertThatThrownBy(() -> contract.place(FOOD, CheckoutRehearsalModels.Scenario.SUCCESS, quoteId, fixtureQuote()))
                .isInstanceOfSatisfying(SwiggyFailure.class, error -> assertThat(error.status).isEqualTo(HttpStatus.UNAUTHORIZED));
        assertThat(invoked).containsExactly("place_food_order");
    }

    @Test
    void checkoutHistoryDoesNotTreatOtherOrdersOrPendingPaymentsAsConfirmation() {
        var quoteId = UUID.randomUUID();
        var expected = CheckoutFixtureWire.orderReference(FOOD, quoteId);
        var invoked = new ArrayList<String>();
        var contract = new CheckoutProviderContract((provider, scenario, id, refresh, tool, args) -> {
            invoked.add(tool);
            return MAPPER.valueToTree(Map.of("structuredContent", Map.of("orders", List.of(
                Map.of("orderId", "fixture-unrelated-order", "orderStatus", "CONFIRMED", "orderTotal", "₹615.00"),
                Map.of("orderId", expected, "orderStatus", "PENDING_PAYMENT", "orderTotal", "₹615.00")))));
        });
        var outcome = contract.reconcile(FOOD, CheckoutRehearsalModels.Scenario.TIMEOUT_UNKNOWN, quoteId, fixtureQuote(), expected);
        assertThat(outcome.state()).isEqualTo(CheckoutRehearsalModels.State.UNKNOWN);
        assertThat(outcome.orders()).isEmpty();
        assertThat(invoked).containsExactly("get_food_orders");
    }

    private static CheckoutRehearsalModels.Snapshot fixtureQuote() {
        return new CheckoutRehearsalModels.Snapshot("fixture-cart", "fixture-home", "Cash", "Fixture Kitchen",
            "Fixture address", List.of(), List.of(), List.of(), List.of("Fixture Kitchen"), 61_500L);
    }

    private static Map<String, String> localized(String name) {
        return Map.of(name, "string", "latitude", "number", "longitude", "number");
    }

    private static String tool(String name, Map<String, String> fields, String... required) {
        var result = MAPPER.createObjectNode().put("name", name);
        var schema = result.putObject("inputSchema").put("type", "object");
        var properties = schema.putObject("properties");
        fields.forEach((field, type) -> properties.putObject(field).put("type", type));
        var array = schema.putArray("required");
        for (String field : required) array.add(field);
        return result.toString();
    }

    private static StubResponse toolList(Incoming request, String... tools) {
        return rpc(request, "{\"tools\":[" + String.join(",", tools) + "]}");
    }

    private static JsonNode arguments(Incoming request) {
        return request.body().path("params").path("arguments");
    }

    private StubResponse standardReply(Incoming request) {
        return switch (request.method()) {
            case "initialize" -> rpc(request, "{\"protocolVersion\":\"2025-11-25\",\"capabilities\":{\"tools\":{}}}");
            case "notifications/initialized" -> new StubResponse(202, "", Map.of());
            case "tools/list" -> rpc(request, "{\"tools\":[" + ADDRESS_SCHEMA + ","
                    + ("/food".equals(request.path()) ? RESTAURANT_SCHEMA : PRODUCT_SCHEMA)
                    + ",{\"name\":\"checkout\",\"inputSchema\":{\"type\":\"object\",\"properties\":{}}}]}");
            case "tools/call" -> switch (request.tool()) {
                case "get_addresses" -> rpc(request, ADDRESS_PAYLOAD);
                case "search_products" -> rpc(request, PRODUCT_PAYLOAD);
                default -> throw new AssertionError(request.tool());
            };
            default -> throw new AssertionError(request.method());
        };
    }

    private static SwiggyGateway.Connection connection(String name) {
        var connection = new SwiggyGateway.Connection();
        connection.tokens = new SwiggyOAuth.Tokens("fixture-access-" + name, "fixture-refresh-" + name, Instant.now().plusSeconds(5000));
        return connection;
    }

    private static StubResponse tokens(String name) {
        return json("{\"access_token\":\"fixture-access-" + name + "\",\"refresh_token\":\"fixture-refresh-" + name
                + "\",\"expires_in\":7200,\"token_type\":\"Bearer\"}");
    }

    private static StubResponse rpc(Incoming request, String value) {
        return json("{\"jsonrpc\":\"2.0\",\"id\":" + request.body().path("id").asLong() + ",\"result\":" + value + "}");
    }

    private static StubResponse json(String value) {
        return new StubResponse(200, value, Map.of("Content-Type", List.of("application/json")));
    }

    private static Incoming decode(HttpRequest request) throws Exception {
        var body = new CompletableFuture<byte[]>();
        var bytes = new ByteArrayOutputStream();
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<ByteBuffer>() {
            @Override
            public void onSubscribe(Flow.Subscription subscription) {
                subscription.request(Long.MAX_VALUE);
            }

            @Override
            public void onNext(ByteBuffer value) {
                byte[] part = new byte[value.remaining()];
                value.get(part);
                bytes.writeBytes(part);
            }

            @Override
            public void onError(Throwable error) {
                body.completeExceptionally(error);
            }

            @Override
            public void onComplete() {
                body.complete(bytes.toByteArray());
            }
        });
        byte[] requestBody = body.get(1, TimeUnit.SECONDS);
        return new Incoming(request, requestBody.length == 0 ? MAPPER.nullNode() : MAPPER.readTree(requestBody));
    }

    private record StubResponse(int status, String body, Map<String, List<String>> headers) {}

    private record FixtureHttpResponse(HttpRequest request, StubResponse response) implements HttpResponse<byte[]> {
        @Override public int statusCode() { return response.status(); }
        @Override public Optional<HttpResponse<byte[]>> previousResponse() { return Optional.empty(); }
        @Override public HttpHeaders headers() { return HttpHeaders.of(response.headers(), (name, value) -> true); }
        @Override public byte[] body() { return response.body().getBytes(StandardCharsets.UTF_8); }
        @Override public Optional<SSLSession> sslSession() { return Optional.empty(); }
        @Override public URI uri() { return request.uri(); }
        @Override public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
    }

    private record Incoming(HttpRequest request, JsonNode body) {
        String path() { return request.uri().getPath(); }
        String header(String name) { return request.headers().firstValue(name).orElse(""); }
        String method() { return body.path("method").asText(); }
        String tool() { return body.path("params").path("name").asText(); }
    }
}
