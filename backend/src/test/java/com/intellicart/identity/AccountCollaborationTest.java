package com.intellicart.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("postgres")
@Testcontainers(disabledWithoutDocker = true)
class AccountCollaborationTest {
    @Container
    static final PostgreSQLContainer<?> DATABASE = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void connect(DynamicPropertyRegistry registry) {
        registry.add("JDBC_DATABASE_URL", DATABASE::getJdbcUrl);
        registry.add("JDBC_DATABASE_USER", DATABASE::getUsername);
        registry.add("JDBC_DATABASE_PASSWORD", DATABASE::getPassword);
    }

    @LocalServerPort
    int port;

    @Autowired
    ObjectMapper json;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void rotatesSessionAndCsrfAndRemembersHouseholdsAfterLogout() throws Exception {
        Browser user = new Browser();
        JsonNode first = user.get("/api/account/session");
        assertThat(first.path("enabled").asBoolean()).isTrue();
        assertThat(first.path("user").isNull()).isTrue();
        String unsignedCookie = user.cookie("INTELLICART_SESSION");
        String unsignedToken = user.cookie("XSRF-TOKEN");

        Map<String, Object> form = registration("Owner_auth@Example.test", "Alex");
        assertThat(user.post("/api/account/register", form, null).statusCode()).isEqualTo(403);
        JsonNode created = user.post("/api/account/register", form);
        assertThat(created.path("user").path("email").asText()).isEqualTo("owner_auth@example.test");
        assertThat(user.cookie("INTELLICART_SESSION")).isNotEqualTo(unsignedCookie);
        assertThat(user.cookie("XSRF-TOKEN")).isNotEqualTo(unsignedToken);
        assertThat(user.post("/api/households", Map.of("name", "Rejected"), unsignedToken).statusCode()).isEqualTo(403);
        String householdId = user.post("/api/households", Map.of("name", "Sunday kitchen")).path("activeHouseholdId").asText();
        assertThat(householdId).isNotBlank();

        String hash = jdbc.queryForObject("SELECT password_hash FROM app_users WHERE email = ?", String.class, "owner_auth@example.test");
        assertThat(hash).hasSize(96).isNotEqualTo(form.get("password"));

        assertThat(user.get("/api/account/preferences").path("maxPrepMinutes").isNull()).isTrue();
        JsonNode preferences = user.post("/api/account/preferences", Map.of("vegetarian", true,
            "excludedAllergens", List.of(" Milk ", "EGG", "milk"), "maxPrepMinutes", 25));
        assertThat(preferences.path("vegetarian").asBoolean()).isTrue();
        assertThat(preferences.path("excludedAllergens")).hasSize(2);
        assertThat(preferences.path("excludedAllergens").path(0).asText()).isEqualTo("milk");

        String signedInCookie = user.cookie("INTELLICART_SESSION");
        String signedInToken = user.cookie("XSRF-TOKEN");
        assertThat(user.post("/api/account/logout", Map.of()).path("user").isNull()).isTrue();
        assertThat(user.cookie("INTELLICART_SESSION")).isNotEqualTo(signedInCookie);
        assertThat(user.cookie("XSRF-TOKEN")).isNotEqualTo(signedInToken);
        assertThat(user.send("GET", "/api/households", null, null).statusCode()).isEqualTo(401);
        assertThat(user.send("GET", "/api/account/export", null, null).statusCode()).isEqualTo(401);

        Browser returned = new Browser();
        returned.get("/api/account/session");
        assertThat(returned.post("/api/account/login", Map.of("email", "owner_auth@example.test", "password", "bad"),
            returned.cookie("XSRF-TOKEN")).statusCode()).isEqualTo(401);
        JsonNode login = returned.post("/api/account/login", Map.of("email", "owner_auth@example.test", "password", form.get("password")));
        assertThat(login.path("activeHouseholdId").asText()).isEqualTo(householdId);
        assertThat(login.path("households").path(0).path("role").asText()).isEqualTo("OWNER");
        assertThat(returned.get("/api/account/preferences")).isEqualTo(preferences);
        JsonNode exported = returned.get("/api/account/export");
        assertThat(exported.path("user").path("email").asText()).isEqualTo("owner_auth@example.test");
        assertThat(exported.path("user").has("password")).isFalse();
        assertThat(exported.path("preferences")).isEqualTo(preferences);
    }

    @Test
    void sharesInviteAndSettlementsAcrossSessionsWithoutCrossHouseholdAccess() throws Exception {
        Browser owner = signedIn("owner_collab@example.test", "Sam");
        Browser member = signedIn("member_collab@example.test", "Sam");
        Browser stranger = signedIn("stranger_collab@example.test", "Jordan");
        String house = owner.post("/api/households", Map.of("name", "Shared kitchen")).path("activeHouseholdId").asText();
        String other = stranger.post("/api/households", Map.of("name", "Other kitchen")).path("activeHouseholdId").asText();
        String path = "/api/households/" + house;
        assertThat(stranger.send("GET", path + "/members", null, null).statusCode()).isEqualTo(404);

        String original = owner.post(path + "/invitations", Map.of("email", "member_collab@example.test")).path("token").asText();
        String fresh = owner.post(path + "/invitations", Map.of("email", "MEMBER_COLLAB@example.test")).path("token").asText();
        assertThat(original).isNotEqualTo(fresh);
        String expectedDigest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(fresh.getBytes(StandardCharsets.UTF_8)));
        assertThat(jdbc.queryForObject("SELECT token_digest FROM household_invitations WHERE token_digest = ?",
            String.class, expectedDigest)).isEqualTo(expectedDigest).isNotEqualTo(fresh);
        assertThat(member.post("/api/households/invitations/accept", Map.of("token", original),
            member.cookie("XSRF-TOKEN")).statusCode()).isEqualTo(404);
        assertThat(stranger.post("/api/households/invitations/accept", Map.of("token", fresh),
            stranger.cookie("XSRF-TOKEN")).statusCode()).isEqualTo(404);
        JsonNode accepted = member.post("/api/households/invitations/accept", Map.of("token", fresh));
        assertThat(accepted.path("activeHouseholdId").asText()).isEqualTo(house);
        assertThat(member.post("/api/households/invitations/accept", Map.of("token", fresh),
            member.cookie("XSRF-TOKEN")).statusCode()).isEqualTo(404);
        assertThat(member.post(path + "/invitations", Map.of("email", "x@example.test"),
            member.cookie("XSRF-TOKEN")).statusCode()).isEqualTo(403);

        JsonNode group = owner.post(path + "/groups", Map.of("name", "Sunday curry"));
        String groupId = group.path("id").asText();
        String groupPath = path + "/groups/" + groupId;
        assertThat(member.get(groupPath).path("members").size()).isEqualTo(2);
        assertThat(stranger.send("GET", path + "/groups/" + groupId, null, null).statusCode()).isEqualTo(404);
        assertThat(stranger.send("GET", "/api/households/" + other + "/groups/" + groupId, null, null).statusCode()).isEqualTo(404);
        String a = owner.get("/api/account/session").path("user").path("id").asText();
        String b = accepted.path("user").path("id").asText();
        String outsider = stranger.get("/api/account/session").path("user").path("id").asText();

        Map<String, Object> invalid = Map.of("totalPaise", 101, "members", List.of(
            Map.of("userId", a, "weight", 2, "paidPaise", 101), Map.of("userId", outsider, "weight", 1, "paidPaise", 0)));
        assertThat(member.post(groupPath + "/settle", invalid, member.cookie("XSRF-TOKEN")).statusCode()).isEqualTo(400);

        var bill = Map.of("totalPaise", 101, "subtotalPaise", 100, "taxPaise", 3, "deliveryPaise", 5, "discountPaise", 7,
            "members", List.of(Map.of("userId", a, "weight", 2, "paidPaise", 101),
                Map.of("userId", b, "weight", 1, "paidPaise", 0)));
        JsonNode result = member.post(groupPath + "/settle", bill).path("latestSettlement");
        assertThat(result.path("totalPaise").asLong()).isEqualTo(101);
        assertThat(result.path("deliveryPaise").asLong()).isEqualTo(5);
        assertThat(result.path("settlements").path(0).path("payerId").asText()).isEqualTo(b);
        assertThat(result.path("settlements").path(0).path("payeeId").asText()).isEqualTo(a);
        assertThat(result.path("settlements").path(0).path("amountPaise").asLong()).isEqualTo(34);
        assertThat(owner.get(groupPath).path("latestSettlement")).isEqualTo(result);
        assertThat(owner.post(groupPath + "/rename", Map.of("name", "Sunday dinner")).path("name").asText()).isEqualTo("Sunday dinner");
        assertThat(owner.get(path + "/groups").path(0).path("latestSettlement")).isEqualTo(result);
    }

    @Test
    void acceptsTheSameInvitationOnlyOnceUnderConcurrentRequests() throws Exception {
        Browser owner = signedIn("owner_race@example.test", "Owner");
        Browser recipient = signedIn("recipient_race@example.test", "Recipient");
        Browser second = new Browser();
        second.get("/api/account/session");
        second.post("/api/account/login", Map.of("email", "recipient_race@example.test", "password", "prototype-password-21"));
        String house = owner.post("/api/households", Map.of("name", "Group kitchen")).path("activeHouseholdId").asText();
        String token = owner.post("/api/households/" + house + "/invitations", Map.of("email", "recipient_race@example.test"))
            .path("token").asText();
        var request = Map.of("token", token);
        CompletableFuture<HttpResponse<String>> first = recipient.postAsync("/api/households/invitations/accept", request);
        CompletableFuture<HttpResponse<String>> concurrent = second.postAsync("/api/households/invitations/accept", request);
        assertThat(List.of(first.get().statusCode(), concurrent.get().statusCode())).containsExactlyInAnyOrder(200, 404);
        assertThat(owner.get("/api/households/" + house + "/members").size()).isEqualTo(2);
    }

    @Test
    void itemizesChargesAndKeepsMealPreferencesOptInAndPerMember() throws Exception {
        Browser owner = signedIn("owner_lines@example.test", "Owner");
        Browser recipient = signedIn("recipient_lines@example.test", "Recipient");
        String house = owner.post("/api/households", Map.of("name", "Group kitchen")).path("activeHouseholdId").asText();
        String path = "/api/households/" + house;
        String token = owner.post(path + "/invitations", Map.of("email", "recipient_lines@example.test")).path("token").asText();
        JsonNode accepted = recipient.post("/api/households/invitations/accept", Map.of("token", token));
        String a = owner.get("/api/account/session").path("user").path("id").asText();
        String b = accepted.path("user").path("id").asText();
        String groupId = owner.post(path + "/groups", Map.of("name", "Itemized dinner")).path("id").asText();
        String group = path + "/groups/" + groupId;

        owner.post("/api/account/preferences", Map.of("vegetarian", true, "excludedAllergens", List.of("Private"), "maxPrepMinutes", 45));
        assertThat(owner.get(group).path("mealPreferences")).isEmpty();
        var preference = Map.of("vegetarian", true, "excludedAllergens", List.of(" Milk "), "maxPrepMinutes", 25);
        assertThat(recipient.post(group + "/preferences", preference).path("mealPreferences")
            .path(0).path("userId").asText()).isEqualTo(b);
        assertThat(owner.get(group).path("mealPreferences").path(0).path("excludedAllergens").path(0).asText()).isEqualTo("milk");
        assertThat(owner.post(group + "/preferences/remove", Map.of()).path("mealPreferences")).hasSize(1);

        var members = List.of(Map.of("userId", a, "weight", 2, "paidPaise", 101),
            Map.of("userId", b, "weight", 1, "paidPaise", 0));
        var items = List.of(Map.of("name", "Curry", "amountPaise", 99, "members", List.of(Map.of("userId", a, "weight", 1))),
            Map.of("name", "Bread", "amountPaise", 1, "members", List.of(Map.of("userId", b, "weight", 1))));
        var shared = Map.of("totalPaise", 101, "subtotalPaise", 100, "taxPaise", 3, "deliveryPaise", 5,
            "discountPaise", 7, "members", members, "items", items);
        JsonNode settlement = owner.post(group + "/settle", shared).path("latestSettlement");
        assertThat(settlement.path("items")).hasSize(2);
        assertThat(settlement.path("items").path(0).path("members").path(0).path("owedPaise").asLong()).isEqualTo(99);
        assertThat(settlement.path("settlements").path(0).path("amountPaise").asLong()).isEqualTo(4);
        var costs = new java.util.HashMap<String, JsonNode>();
        settlement.path("shares").forEach(share -> costs.put(share.path("userId").asText(), share));
        assertThat(costs.get(a).path("itemPaise").asLong()).isEqualTo(99);
        assertThat(costs.get(a).path("discountPaise").asLong()).isEqualTo(7);
        assertThat(costs.get(b).path("taxPaise").asLong()).isEqualTo(1);
        assertThat(costs.get(b).path("deliveryPaise").asLong()).isEqualTo(2);
        assertThat(recipient.get(group).path("latestSettlement")).isEqualTo(settlement);
        assertThat(recipient.post(group + "/preferences/remove", Map.of()).path("mealPreferences")).isEmpty();

        var mismatched = Map.of("totalPaise", 101, "members", members, "items", items);
        assertThat(owner.post(group + "/settle", mismatched, owner.cookie("XSRF-TOKEN")).statusCode()).isEqualTo(400);
        assertThat(owner.get(group).path("latestSettlement")).isEqualTo(settlement);

        JsonNode replacement = owner.post(group + "/settle", Map.of("totalPaise", 101, "members", members))
            .path("latestSettlement");
        assertThat(replacement.path("items")).isEmpty();
        assertThat(replacement.path("shares").path(0).path("itemPaise").isNull()).isTrue();
    }

    private Browser signedIn(String email, String name) throws Exception {
        var browser = new Browser();
        browser.get("/api/account/session");
        browser.post("/api/account/register", registration(email, name));
        return browser;
    }

    private static Map<String, Object> registration(String email, String name) {
        return Map.of("email", email, "displayName", name, "password", "prototype-password-21");
    }

    private final class Browser {
        private final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER);
        private final HttpClient http = HttpClient.newBuilder().cookieHandler(cookies).build();

        String cookie(String name) {
            return cookies.getCookieStore().getCookies().stream().filter(cookie -> cookie.getName().equals(name))
                .findFirst().orElseThrow().getValue();
        }

        JsonNode get(String path) throws Exception {
            return body(send("GET", path, null, null));
        }

        JsonNode post(String path, Object payload) throws Exception {
            return body(post(path, payload, cookie("XSRF-TOKEN")));
        }

        HttpResponse<String> post(String path, Object payload, String csrf) throws Exception {
            return send("POST", path, payload, csrf);
        }

        CompletableFuture<HttpResponse<String>> postAsync(String path, Object payload) throws Exception {
            return http.sendAsync(request("POST", path, payload, cookie("XSRF-TOKEN")), HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> send(String method, String path, Object payload, String csrf) throws Exception {
            return http.send(request(method, path, payload, csrf), HttpResponse.BodyHandlers.ofString());
        }

        private HttpRequest request(String method, String path, Object payload, String csrf) throws Exception {
            var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
            if (csrf != null) {
                request.header("X-XSRF-TOKEN", csrf);
            }
            if (payload == null) {
                return request.method(method, HttpRequest.BodyPublishers.noBody()).build();
            }
            return request.header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build();
        }

        private JsonNode body(HttpResponse<String> response) throws Exception {
            assertThat(response.statusCode()).withFailMessage("Unexpected response %s: %s", response.statusCode(), response.body())
                .isEqualTo(200);
            return json.readTree(response.body());
        }
    }
}
