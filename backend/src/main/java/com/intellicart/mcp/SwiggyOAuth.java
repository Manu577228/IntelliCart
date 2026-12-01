package com.intellicart.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.springframework.web.util.UriComponentsBuilder;

final class SwiggyOAuth {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();
    private static final long PENDING_SECONDS = 600;

    record Pending(String state, String verifier, Instant expiresAt, URI authorizationUrl) {
        @Override
        public String toString() {
            return "Swiggy OAuth pending";
        }
    }

    record Tokens(String access, String refresh, Instant expiresAt) {
        @Override
        public String toString() {
            return "Swiggy OAuth tokens";
        }
    }

    private final SwiggyHttp http;
    private final URI redirectUri;
    private String clientId;

    SwiggyOAuth(SwiggyHttp http, URI redirectUri) {
        this.http = http;
        this.redirectUri = redirectUri;
    }

    Pending start() {
        String verifier = randomValue();
        String state = randomValue();
        URI authorizationUrl = UriComponentsBuilder.fromUri(SwiggyHttp.SWIGGY.resolve("/auth/authorize"))
                .queryParam("response_type", "{type}")
                .queryParam("client_id", "{id}")
                .queryParam("redirect_uri", "{redirect}")
                .queryParam("code_challenge", "{challenge}")
                .queryParam("code_challenge_method", "{method}")
                .queryParam("state", "{state}")
                .queryParam("scope", "{scope}")
                .encode().buildAndExpand("code", registeredClient(), redirectUri, challenge(verifier), "S256", state, "mcp:tools")
                .toUri();
        return new Pending(state, verifier, Instant.now().plusSeconds(PENDING_SECONDS), authorizationUrl);
    }

    Tokens exchange(Pending pending, String code) {
        return readTokens(http.post("/auth/token", Map.of(
                "grant_type", "authorization_code", "client_id", registeredClient(), "redirect_uri", redirectUri.toString(),
                "code", code, "code_verifier", pending.verifier()), null, null, false, false));
    }

    Tokens refresh(Tokens previous) {
        if (previous.refresh() == null) throw SwiggyFailure.auth();
        return readTokens(http.post("/auth/token", Map.of(
                "grant_type", "refresh_token", "refresh_token", previous.refresh()), null, null, false, false));
    }

    void revoke(Tokens tokens) {
        http.post("/auth/logout", null, tokens.access(), null, false, true);
    }

    private synchronized String registeredClient() {
        if (clientId == null) {
            JsonNode reply = http.post("/auth/register", Map.of(
                    "client_name", "IntelliCart local prototype",
                    "redirect_uris", List.of(redirectUri.toString()),
                    "grant_types", List.of("authorization_code", "refresh_token"),
                    "response_types", List.of("code"),
                    "token_endpoint_auth_method", "none"), null, null, false, false);
            clientId = requireSafeText(reply.path("client_id"), 512);
        }
        return clientId;
    }

    static boolean matches(Pending pending, String state) {
        return pending != null && state != null && state.length() == pending.state().length()
                && Instant.now().isBefore(pending.expiresAt())
                && MessageDigest.isEqual(pending.state().getBytes(StandardCharsets.US_ASCII), state.getBytes(StandardCharsets.US_ASCII));
    }

    private static Tokens readTokens(JsonNode reply) {
        String access = requireSafeText(reply.path("access_token"), 16_384);
        String refresh = reply.path("refresh_token").isMissingNode() ? null : requireSafeText(reply.path("refresh_token"), 16_384);
        JsonNode expires = reply.path("expires_in");
        if (!"bearer".equalsIgnoreCase(reply.path("token_type").asText())
                || !expires.isIntegralNumber() || !expires.canConvertToLong()
                || expires.asLong() < 1 || expires.asLong() > 31L * 86_400) {
            throw SwiggyFailure.malformed();
        }
        return new Tokens(access, refresh, Instant.now().plusSeconds(expires.asLong()));
    }

    private static String requireSafeText(JsonNode node, int max) {
        if (!node.isTextual()) throw SwiggyFailure.malformed();
        String value = node.textValue();
        if (value.isBlank() || value.length() > max || value.chars().anyMatch(c -> c <= 0x20 || c >= 0x7f)) {
            throw SwiggyFailure.malformed();
        }
        return value;
    }

    private static String randomValue() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return BASE64_URL.encodeToString(bytes);
    }

    private static String challenge(String verifier) {
        try {
            return BASE64_URL.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
