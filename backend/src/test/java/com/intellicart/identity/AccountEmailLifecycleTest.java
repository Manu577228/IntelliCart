package com.intellicart.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "intellicart.mcp.enabled=true")
@ActiveProfiles("postgres")
@Testcontainers(disabledWithoutDocker = true)
class AccountEmailLifecycleTest {
    private static final String ACCOUNT = "/api/account";
    private static final String SESSION = ACCOUNT + "/session";
    private static final String VERIFY = ACCOUNT + "/email-verification/complete";
    private static final String RESEND = ACCOUNT + "/email-verification/request";
    private static final String REQUEST_RESET = ACCOUNT + "/password-recovery/request";
    private static final String RESET = ACCOUNT + "/password-recovery/complete";
    private static final String PROVIDER = "/api/integrations/swiggy/status";
    private static final String EMAIL_ORIGIN = "http://localhost:5173";
    private static final String FIXTURE_PASSWORD = "sample-password-21";
    private static final String NEW_FIXTURE_PASSWORD = "replacement-password-31";

    @Container
    static final PostgreSQLContainer<?> DATABASE = new PostgreSQLContainer<>("postgres:16-alpine");
    @Container
    static final GenericContainer<?> MAILBOX = new GenericContainer<>("axllent/mailpit:v1.27.4")
        .withExposedPorts(1025, 8025);

    @DynamicPropertySource
    static void connect(DynamicPropertyRegistry registry) {
        registry.add("JDBC_DATABASE_URL", DATABASE::getJdbcUrl);
        registry.add("JDBC_DATABASE_USER", DATABASE::getUsername);
        registry.add("JDBC_DATABASE_PASSWORD", DATABASE::getPassword);
        registry.add("INTELLICART_EMAIL_ENABLED", () -> "true");
        registry.add("INTELLICART_REQUIRE_VERIFIED_EMAIL", () -> "true");
        registry.add("INTELLICART_EMAIL_PUBLIC_ORIGIN", () -> EMAIL_ORIGIN);
        registry.add("INTELLICART_SMTP_HOST", MAILBOX::getHost);
        registry.add("INTELLICART_SMTP_PORT", () -> MAILBOX.getMappedPort(1025));
    }

    @LocalServerPort
    int port;
    @Autowired
    ObjectMapper json;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    AccountService accounts;

    @Test
    void smtpVerificationIsPurposeBoundSingleUseAndDoesNotSignInNewBrowsers() throws Exception {
        String email = "verify@example.test";
        Browser registered = pending(email);
        Browser differentUser = pending("different@example.test");
        Browser mailboxReader = new Browser();
        assertThat(mailboxReader.get(SESSION).path("user").isNull()).isTrue();
        assertThat(mailboxReader.get(PROVIDER).path("enabled").asBoolean()).isTrue();
        assertThat(registered.get(PROVIDER).path("enabled").asBoolean()).isFalse();
        assertThat(registered.post("/api/households", Map.of("name", "Pending home")).status()).isEqualTo(403);

        MailLink link = waitForMail(email, "verify-email", null);
        assertOnlyDigestIsStored(email, "VERIFY_EMAIL", link.token());
        assertThat(mailboxReader.post(RESET, Map.of("token", link.token(), "password", NEW_FIXTURE_PASSWORD)).status()).isEqualTo(400);
        assertThat(differentUser.post(VERIFY, Map.of("token", link.token())).status()).isEqualTo(403);
        var body = mailboxReader.post(VERIFY, Map.of("token", link.token())).ok();
        assertThat(body.path("user").isNull()).isTrue();

        assertThat(registered.get(SESSION).path("user").path("emailVerified").asBoolean()).isTrue();
        assertThat(registered.get(PROVIDER).path("enabled").asBoolean()).isTrue();
        assertThat(registered.post("/api/households", Map.of("name", "Verified home")).ok()
            .path("activeHouseholdId").asText()).isNotBlank();
        assertThat(mailboxReader.post(VERIFY, Map.of("token", link.token())).status()).isEqualTo(400);
    }

    @Test
    void migratedPendingAccountCanRequestAgainAfterExpiration() throws Exception {
        String email = "migrated@example.test";
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO app_users (id, email, display_name, password_hash) VALUES (?, ?, ?, ?)",
            id, email, "Migrated account", accounts.hashPassword(FIXTURE_PASSWORD));
        Browser browser = new Browser();
        browser.get(SESSION);
        var pending = browser.post(ACCOUNT + "/login", Map.of("email", email, "password", FIXTURE_PASSWORD)).ok();
        assertThat(pending.path("user").path("emailVerified").asBoolean()).isFalse();
        assertThat(browser.post(RESEND, Map.of()).status()).isEqualTo(202);

        MailLink expired = waitForMail(email, "verify-email", null);
        jdbc.update("""
            UPDATE account_email_tokens SET issued_at = now() - interval '26 hours',
                expires_at = now() - interval '2 hours'
             WHERE user_id = ? AND purpose = 'VERIFY_EMAIL'
            """, id);
        assertThat(browser.post(VERIFY, Map.of("token", expired.token())).status()).isEqualTo(400);
        assertThat(browser.post(RESEND, Map.of()).status()).isEqualTo(202);
        MailLink fresh = waitForMail(email, "verify-email", expired.id());
        assertThat(!fresh.token().equals(expired.token())).isTrue();
        assertThat(browser.post(VERIFY, Map.of("token", fresh.token())).ok()
            .path("user").path("emailVerified").asBoolean()).isTrue();
    }

    @Test
    void competingPasswordResetsRevokeAllSessionsAndRecoveryRequestDoesNotRevealAccount() throws Exception {
        String email = "recovery@example.test";
        Browser first = pending(email);
        MailLink verification = waitForMail(email, "verify-email", null);
        first.post(VERIFY, Map.of("token", verification.token())).ok();
        first.post("/api/households", Map.of("name", "Recovery home")).ok();

        Browser second = new Browser();
        second.get(SESSION);
        second.post(ACCOUNT + "/login", Map.of("email", email, "password", FIXTURE_PASSWORD)).ok();
        assertThat(second.get(PROVIDER).path("enabled").asBoolean()).isTrue();
        assertThat(second.get(ACCOUNT + "/export").path("user").path("email").asText()).isEqualTo(email);

        Browser recoverer = new Browser();
        recoverer.get(SESSION);
        var known = recoverer.post(REQUEST_RESET, Map.of("email", email));
        var unknown = recoverer.post(REQUEST_RESET, Map.of("email", "unknown-recovery@example.test"));
        assertThat(known.status()).isEqualTo(202);
        assertThat(unknown.status()).isEqualTo(known.status());
        assertThat(unknown.body()).isEqualTo(known.body());

        MailLink expired = waitForMail(email, "recover-password", null);
        assertOnlyDigestIsStored(email, "RESET_PASSWORD", expired.token());
        jdbc.update("""
            UPDATE account_email_tokens SET issued_at = now() - interval '35 minutes',
                expires_at = now() - interval '5 minutes'
             WHERE user_id = (SELECT id FROM app_users WHERE email = ?) AND purpose = 'RESET_PASSWORD'
            """, email);
        assertThat(recoverer.post(RESET, Map.of("token", expired.token(), "password", NEW_FIXTURE_PASSWORD)).status()).isEqualTo(400);
        assertThat(second.get(SESSION).path("user").path("email").asText()).isEqualTo(email);
        assertThat(recoverer.post(REQUEST_RESET, Map.of("email", email)).status()).isEqualTo(202);
        MailLink recovery = waitForMail(email, "recover-password", expired.id());
        assertOnlyDigestIsStored(email, "RESET_PASSWORD", recovery.token());
        assertThat(recoverer.post(VERIFY, Map.of("token", recovery.token())).status()).isEqualTo(400);

        var payload = Map.of("token", recovery.token(), "password", NEW_FIXTURE_PASSWORD);
        CompletableFuture<ApiResult> raceA = recoverer.postAsync(RESET, payload);
        Browser concurrent = new Browser();
        concurrent.get(SESSION);
        CompletableFuture<ApiResult> raceB = concurrent.postAsync(RESET, payload);
        var resultA = raceA.get();
        var resultB = raceB.get();
        assertThat(List.of(resultA.status(), resultB.status())).containsExactlyInAnyOrder(200, 400);
        assertThat((resultA.status() == 200 ? resultA : resultB).ok().path("user").isNull()).isTrue();

        assertThat(first.get(SESSION).path("user").isNull()).isTrue();
        assertThat(second.get(SESSION).path("user").isNull()).isTrue();
        assertThat(first.exchange("GET", "/api/households", null).status()).isEqualTo(401);
        assertThat(second.exchange("GET", ACCOUNT + "/export", null).status()).isEqualTo(401);
        assertThat(second.get(PROVIDER).path("enabled").asBoolean()).isFalse();
        assertThat(recoverer.post(RESET, payload).status()).isEqualTo(400);
        assertThat(recoverer.post(ACCOUNT + "/login", Map.of("email", email, "password", FIXTURE_PASSWORD)).status()).isEqualTo(401);
        assertThat(recoverer.post(ACCOUNT + "/login", Map.of("email", email, "password", NEW_FIXTURE_PASSWORD)).ok()
            .path("activeHouseholdId").asText()).isNotBlank();
    }

    private Browser pending(String email) throws Exception {
        var browser = new Browser();
        assertThat(browser.get(SESSION).path("emailVerificationRequired").asBoolean()).isTrue();
        JsonNode pending = browser.post(ACCOUNT + "/register",
            Map.of("email", email, "displayName", "Account test", "password", FIXTURE_PASSWORD)).ok();
        assertThat(pending.path("emailDeliveryEnabled").asBoolean()).isTrue();
        assertThat(pending.path("user").path("emailVerified").asBoolean()).isFalse();
        assertThat(pending.path("activeHouseholdId").isNull()).isTrue();
        return browser;
    }

    private void assertOnlyDigestIsStored(String email, String purpose, String raw) throws Exception {
        String expected = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(raw.getBytes(StandardCharsets.UTF_8)));
        var stored = jdbc.queryForObject("""
            SELECT t.token_digest FROM account_email_tokens t JOIN app_users u ON t.user_id = u.id
             WHERE u.email = ? AND t.purpose = ? ORDER BY t.issued_at DESC LIMIT 1
            """, String.class, email, purpose);
        assertThat(stored != null && stored.equals(expected) && !stored.equals(raw)).isTrue();
    }

    private MailLink waitForMail(String email, String route, String previousId) throws Exception {
        URI base = URI.create("http://" + MAILBOX.getHost() + ":" + MAILBOX.getMappedPort(8025));
        String query = URLEncoder.encode("to:" + email, StandardCharsets.UTF_8);
        Pattern expected = Pattern.compile(Pattern.quote(EMAIL_ORIGIN + "/" + route + "#token=") + "([A-Za-z0-9_-]{43})");
        HttpClient mailbox = HttpClient.newHttpClient();
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        var checked = new HashSet<String>();
        while (System.nanoTime() < deadline) {
            JsonNode results = json.readTree(mailbox.send(HttpRequest.newBuilder(base.resolve("/api/v1/search?query=" + query))
                .timeout(Duration.ofSeconds(2)).GET().build(), HttpResponse.BodyHandlers.ofString()).body()).path("messages");
            for (JsonNode message : results) {
                String id = message.path("ID").asText();
                if (!id.isBlank() && !id.equals(previousId) && checked.add(id)) {
                    String text = json.readTree(mailbox.send(HttpRequest.newBuilder(base.resolve("/api/v1/message/" + id))
                        .timeout(Duration.ofSeconds(2)).GET().build(), HttpResponse.BodyHandlers.ofString()).body()).path("Text").asText();
                    var link = expected.matcher(text);
                    if (link.find()) {
                        return new MailLink(id, link.group(1));
                    }
                }
            }
            Thread.sleep(50);
        }
        throw new AssertionError("The local SMTP mailbox did not receive the expected account email.");
    }

    private final class Browser {
        private final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER);
        private final HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();

        JsonNode get(String path) throws Exception {
            return exchange("GET", path, null).ok();
        }

        ApiResult post(String path, Object body) throws Exception {
            return exchange("POST", path, body);
        }

        CompletableFuture<ApiResult> postAsync(String path, Object body) throws Exception {
            return client.sendAsync(request("POST", path, body), HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> {
                    try {
                        return parse(response);
                    } catch (Exception invalid) {
                        throw new IllegalStateException("The account API returned invalid JSON.", invalid);
                    }
                });
        }

        ApiResult exchange(String method, String path, Object body) throws Exception {
            return parse(client.send(request(method, path, body), HttpResponse.BodyHandlers.ofString()));
        }

        private HttpRequest request(String method, String path, Object body) throws Exception {
            var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).timeout(Duration.ofSeconds(5));
            if (body == null) {
                return request.method(method, HttpRequest.BodyPublishers.noBody()).build();
            }
            String csrf = cookies.getCookieStore().getCookies().stream().filter(cookie -> cookie.getName().equals("XSRF-TOKEN"))
                .findFirst().orElseThrow().getValue();
            return request.header("Content-Type", "application/json").header("X-XSRF-TOKEN", csrf)
                .method(method, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
        }

        private ApiResult parse(HttpResponse<String> response) throws Exception {
            JsonNode body = response.body().isBlank() ? json.createObjectNode() : json.readTree(response.body());
            return new ApiResult(response.statusCode(), body);
        }
    }

    private record ApiResult(int status, JsonNode body) {
        JsonNode ok() {
            assertThat(status).isEqualTo(200);
            return body;
        }
    }

    private record MailLink(String id, String token) {}
}
