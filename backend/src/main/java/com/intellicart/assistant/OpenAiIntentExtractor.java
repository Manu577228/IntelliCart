package com.intellicart.assistant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.intellicart.assistant.AssistantIntents.Intent;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("postgres")
public class OpenAiIntentExtractor {
    private static final URI RESPONSES_ENDPOINT = URI.create("https://api.openai.com/v1/responses");
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    private final ObjectMapper json;
    private final HttpClient client;
    private final URI endpoint;
    private final String key;
    private final String model;
    private final Semaphore capacity = new Semaphore(4);

    @Autowired
    public OpenAiIntentExtractor(ObjectMapper json, @Value("${OPENAI_API_KEY:}") String key,
            @Value("${INTELLICART_OPENAI_MODEL:}") String model) {
        this(json, ModelHttp.client(),
            RESPONSES_ENDPOINT, key, model);
    }

    OpenAiIntentExtractor(ObjectMapper json, HttpClient client, URI endpoint, String key, String model) {
        this.json = json;
        this.client = client;
        this.endpoint = endpoint;
        this.key = key.strip();
        this.model = model.strip();
    }

    public boolean available() {
        return !key.isEmpty() && !model.isEmpty();
    }

    public Optional<Intent> extract(String message) {
        if (!available() || !capacity.tryAcquire()) return Optional.empty();
        try {
            var request = HttpRequest.newBuilder(endpoint).timeout(REQUEST_TIMEOUT).header("Authorization", "Bearer " + key)
                .header("Content-Type", "application/json").header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload(message)))).build();
            var response = ModelHttp.send(client, request, json, REQUEST_TIMEOUT);
            return response.isEmpty() ? Optional.empty() : decode(response.get());
        } catch (IOException | IllegalArgumentException e) {
            return Optional.empty();
        } finally {
            capacity.release();
        }
    }

    private Map<String, Object> payload(String message) {
        var format = Map.of("type", "json_schema", "name", "household_intent", "schema", StructuredIntent.SCHEMA, "strict", true);
        return Map.of("model", model, "store", false, "instructions", StructuredIntent.INSTRUCTIONS,
            "input", List.of(Map.of("role", "user", "content", message)), "max_output_tokens", 512, "text", Map.of("format", format));
    }

    Optional<Intent> decode(JsonNode response) throws IOException {
        if (response == null || !"completed".equals(response.path("status").asText()) || !response.path("output").isArray()) {
            return Optional.empty();
        }
        JsonNode payload = null;
        for (JsonNode output : response.path("output")) {
            if (!"message".equals(output.path("type").asText()) || !"assistant".equals(output.path("role").asText())) continue;
            for (JsonNode content : output.path("content")) {
                String type = content.path("type").asText();
                if ("refusal".equals(type)) return Optional.empty();
                if ("output_text".equals(type) && content.path("text").isTextual()) {
                    if (payload != null || content.get("text").textValue().length() > 4_096) return Optional.empty();
                    payload = json.readTree(content.get("text").textValue());
                }
            }
        }
        return StructuredIntent.parse(payload);
    }
}
