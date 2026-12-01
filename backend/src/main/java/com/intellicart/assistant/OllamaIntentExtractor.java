package com.intellicart.assistant;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.intellicart.assistant.AssistantIntents.Intent;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Semaphore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("postgres")
class OllamaIntentExtractor {
    private static final Duration TIMEOUT = Duration.ofSeconds(40);
    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "host.docker.internal", "ollama");
    private final ObjectMapper json;
    private final HttpClient client = ModelHttp.client();
    private final Semaphore capacity = new Semaphore(2);
    private final URI endpoint;
    private final String model;

    OllamaIntentExtractor(ObjectMapper json, @Value("${INTELLICART_OLLAMA_URL:}") String origin,
            @Value("${INTELLICART_OLLAMA_MODEL:}") String model) {
        this.json = json;
        this.endpoint = origin.isBlank() ? null : localEndpoint(origin.strip());
        this.model = model.strip();
        if (this.model.toLowerCase(Locale.ROOT).contains("cloud")) {
            throw new IllegalArgumentException("Choose a local Ollama model.");
        }
    }

    boolean available() {
        return endpoint != null && !model.isBlank();
    }

    Optional<Intent> extract(String message) {
        if (!available() || !capacity.tryAcquire()) return Optional.empty();
        try {
            var payload = Map.of("model", model, "stream", false, "format", StructuredIntent.SCHEMA,
                "options", Map.of("temperature", 0, "num_predict", 384),
                "messages", List.of(Map.of("role", "system", "content", StructuredIntent.INSTRUCTIONS),
                    Map.of("role", "user", "content", message)));
            var request = HttpRequest.newBuilder(endpoint).timeout(TIMEOUT)
                .header("Content-Type", "application/json").header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build();
            var response = ModelHttp.send(client, request, json, TIMEOUT);
            if (response.isEmpty() || !response.get().path("done").asBoolean(false)
                    || !"stop".equals(response.get().path("done_reason").asText())) return Optional.empty();
            var reply = response.get().path("message");
            var content = reply.path("content");
            if (!"assistant".equals(reply.path("role").asText()) || !content.isTextual()
                    || content.textValue().length() > 4_096) return Optional.empty();
            return StructuredIntent.parse(json.readTree(content.textValue()));
        } catch (IOException | IllegalArgumentException failure) {
            return Optional.empty();
        } finally {
            capacity.release();
        }
    }

    private static URI localEndpoint(String origin) {
        URI base = URI.create(origin);
        if (!"http".equals(base.getScheme()) || base.getHost() == null || !LOCAL_HOSTS.contains(base.getHost())
                || base.getPort() <= 0 || base.getPort() > 65535 || base.getUserInfo() != null || base.getQuery() != null
                || base.getFragment() != null || (!base.getPath().isEmpty() && !base.getPath().equals("/"))) {
            throw new IllegalArgumentException("Configure the Ollama loopback origin and port.");
        }
        return base.resolve("/api/chat");
    }
}
