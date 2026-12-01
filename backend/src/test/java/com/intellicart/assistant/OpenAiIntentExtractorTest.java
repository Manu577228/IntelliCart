package com.intellicart.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.intellicart.assistant.AssistantIntents.Kind;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class OpenAiIntentExtractorTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void structuredResponseUsesOnlyTheMessageAndPlansWithIntegerPaise() throws Exception {
        String prompt = "Feed three of us across a week for INR 1,710.35";
        AtomicReference<JsonNode> sent = new AtomicReference<>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/responses", exchange -> {
            try (exchange) {
                sent.set(json.readTree(exchange.getRequestBody()));
                var data = response("""
                    {"intent":"MEAL_PLAN","days":7,"servings":3,"budgetPaise":171035,
                     "maxPrepMinutes":null,"vegetarian":null,"excludedAllergens":["dairy"]}
                    """);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, data.length);
                exchange.getResponseBody().write(data);
            }
        });
        server.start();
        try {
            URI endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/responses");
            var result = extractor(endpoint, "test-key").extract(prompt).orElseThrow();
            assertThat(result.plan().budgetPaise()).isEqualTo(171035);
            assertThat(result.plan().excludedAllergens()).containsExactly("dairy");
            assertThat(result.plan().servings()).isEqualTo(3);
            assertThat(sent.get().path("store").booleanValue()).isFalse();
            assertThat(sent.get().path("tools").isMissingNode()).isTrue();
            assertThat(sent.get().path("input").get(0).path("content").textValue()).isEqualTo(prompt);
            assertThat(sent.get().path("text").path("format").path("strict").booleanValue()).isTrue();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void missingAndUnsafeFieldsCannotBecomeAnAction() throws Exception {
        var extractor = extractor(URI.create("http://127.0.0.1:1"), "");
        assertThat(extractor.available()).isFalse();
        assertThat(extractor.extract("No network requested")).isEmpty();

        var unsupported = json.readTree(response("""
            {"intent":"PLACE_ORDER","days":1,"servings":1,"budgetPaise":100,
             "maxPrepMinutes":30,"vegetarian":true,"excludedAllergens":[]}
            """));
        assertThat(extractor.decode(unsupported)).isEmpty();

        var missing = json.readTree(response("""
            {"intent":"MEAL_PLAN","days":null,"servings":2,"budgetPaise":100,
             "maxPrepMinutes":30,"vegetarian":true,"excludedAllergens":[]}
            """));
        assertThat(extractor.decode(missing).orElseThrow().clarification()).isEqualTo(AssistantIntents.MEAL_DETAILS);

        var invalid = json.readTree(response("""
            {"intent":"MEAL_PLAN","days":8,"servings":2,"budgetPaise":100,
             "maxPrepMinutes":30,"vegetarian":true,"excludedAllergens":[]}
            """));
        assertThat(extractor.decode(invalid).orElseThrow().plan()).isNull();

        var transaction = json.readTree(response("""
            {"intent":"CART_REVIEW","days":null,"servings":null,"budgetPaise":null,
             "maxPrepMinutes":null,"vegetarian":null,"excludedAllergens":[]}
            """));
        assertThat(extractor.decode(transaction).orElseThrow().kind()).isEqualTo(Kind.CART_REVIEW);
    }

    @Test
    void oversizedProviderOutputFallsBackWithoutParsing() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                byte[] data = "x".repeat(70_000).getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, data.length);
                exchange.getResponseBody().write(data);
            }
        });
        server.start();
        try {
            URI endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
            assertThat(extractor(endpoint, "test-key").extract("Plan dinner")).isEmpty();
        } finally {
            server.stop(0);
        }
    }

    private OpenAiIntentExtractor extractor(URI endpoint, String key) {
        return new OpenAiIntentExtractor(json, HttpClient.newHttpClient(), endpoint, key, "fixture-model");
    }

    private byte[] response(String value) throws java.io.IOException {
        return json.writeValueAsBytes(Map.of("status", "completed", "output", List.of(Map.of("type", "message",
            "role", "assistant", "content", List.of(Map.of("type", "output_text", "text", value))))));
    }
}
