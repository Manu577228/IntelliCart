package com.intellicart.mcp;

import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;

final class SwiggyHttp {
    static final URI SWIGGY = URI.create("https://mcp.swiggy.com");
    private static final int MAX_BODY_BYTES = 1_048_576;

    private final URI origin;
    private final Function<HttpRequest, CompletableFuture<HttpResponse<byte[]>>> exchange;
    private final ObjectMapper mapper;
    private final ObjectReader reader;

    SwiggyHttp(ObjectMapper mapper) {
        this(SWIGGY, productionExchange(), mapper);
    }

    SwiggyHttp(URI origin, Function<HttpRequest, CompletableFuture<HttpResponse<byte[]>>> exchange, ObjectMapper mapper) {
        this.origin = origin;
        this.exchange = exchange;
        this.mapper = mapper;
        this.reader = mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS,
                DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    }

    private static Function<HttpRequest, CompletableFuture<HttpResponse<byte[]>>> productionExchange() {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        return request -> client.sendAsync(request, ignored -> new BoundedBody());
    }

    JsonNode post(String path, Object body, String token, String version, boolean mcp, boolean allowEmpty) {
        try {
            HttpRequest.BodyPublisher publisher = body == null ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofByteArray(mapper.writeValueAsBytes(body));
            HttpRequest.Builder request = HttpRequest.newBuilder(origin.resolve(path))
                    .timeout(Duration.ofSeconds(7)).POST(publisher)
                    .header("Content-Type", "application/json")
                    .header("Accept", mcp ? "application/json, text/event-stream" : "application/json");
            if (token != null) request.header("Authorization", "Bearer " + token);
            if (version != null) request.header("MCP-Protocol-Version", version);

            HttpResponse<byte[]> response = send(request.build());
            int status = response.statusCode();
            if (status == 429) throw SwiggyFailure.throttled(retryAfter(response.headers().firstValue("Retry-After").orElse("")));
            if (status == 419) throw SwiggyFailure.revoked();
            if (status == 401) throw SwiggyFailure.auth();
            if (status == 403) throw SwiggyFailure.forbidden();
            if (status >= 500) throw SwiggyFailure.unavailable();
            if (status < 200 || status >= 300) {
                if (status == 400 && "/auth/token".equals(path)) throw SwiggyFailure.auth();
                throw SwiggyFailure.rejected();
            }

            if (allowEmpty && response.body().length == 0) return mapper.nullNode();
            String contentType = response.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
            if (!contentType.split(";", 2)[0].trim().equals("application/json")) throw SwiggyFailure.malformed();
            JsonNode node = reader.readTree(response.body());
            if (node == null || !node.isObject()) throw SwiggyFailure.malformed();
            return node;
        } catch (JacksonException | IllegalArgumentException ignored) {
            throw SwiggyFailure.malformed();
        } catch (IOException ignored) {
            throw SwiggyFailure.unavailable();
        }
    }

    JsonNode readResultEnvelope(String text) {
        try {
            JsonNode node = reader.readTree(text);
            if (node == null || !node.isObject()) throw SwiggyFailure.malformed();
            return node;
        } catch (JacksonException ignored) {
            throw SwiggyFailure.malformed();
        }
    }

    private HttpResponse<byte[]> send(HttpRequest request) {
        var response = exchange.apply(request);
        try {
            return response.get(8, TimeUnit.SECONDS);
        } catch (ExecutionException ignored) {
            throw SwiggyFailure.unavailable();
        } catch (TimeoutException ignored) {
            response.cancel(true);
            throw SwiggyFailure.unavailable();
        } catch (InterruptedException ignored) {
            response.cancel(true);
            Thread.currentThread().interrupt();
            throw SwiggyFailure.unavailable();
        }
    }

    private static Duration retryAfter(String header) {
        Duration fallback = Duration.ofSeconds(5);
        try {
            long seconds = Long.parseLong(header);
            return Duration.ofSeconds(Math.max(seconds, 1));
        } catch (NumberFormatException ignored) {
            try {
                Instant when = ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                Duration remaining = Duration.between(Instant.now(), when);
                return remaining.isNegative() ? fallback : remaining;
            } catch (DateTimeParseException invalidDate) {
                return fallback;
            }
        }
    }

    private static final class BoundedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> delegate = HttpResponse.BodySubscribers.ofByteArray();
        private Flow.Subscription subscription;
        private long remaining = MAX_BODY_BYTES;

        @Override
        public CompletionStage<byte[]> getBody() {
            return delegate.getBody();
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            delegate.onSubscribe(subscription);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) remaining -= buffer.remaining();
            if (remaining < 0) {
                subscription.cancel();
                delegate.onError(new IOException("Swiggy response exceeds maximum size"));
                return;
            }
            delegate.onNext(buffers);
        }

        @Override
        public void onError(Throwable error) {
            delegate.onError(error);
        }

        @Override
        public void onComplete() {
            delegate.onComplete();
        }
    }
}
