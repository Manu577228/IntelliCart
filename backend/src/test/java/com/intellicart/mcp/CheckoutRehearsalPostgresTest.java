package com.intellicart.mcp;

import static com.intellicart.mcp.CheckoutRehearsalModels.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.intellicart.household.HouseholdAccess.Membership;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(properties = "INTELLICART_EMAIL_VERIFICATION_REQUIRED=false")
@AutoConfigureMockMvc
@ActiveProfiles("postgres")
@Testcontainers(disabledWithoutDocker = true)
class CheckoutRehearsalPostgresTest {
    private static final String API = "/api/integrations/swiggy/checkout";
    private static final String HOUSEHOLD = "X-IntelliCart-Household";
    private static final String CSRF = "X-XSRF-TOKEN";

    @Container
    static final PostgreSQLContainer<?> DATABASE = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("JDBC_DATABASE_URL", DATABASE::getJdbcUrl);
        registry.add("JDBC_DATABASE_USER", DATABASE::getUsername);
        registry.add("JDBC_DATABASE_PASSWORD", DATABASE::getPassword);
    }

    @Autowired CheckoutRehearsalService service;
    @Autowired JdbcTemplate sql;
    @Autowired MockMvc http;
    @Autowired ObjectMapper json;

    @Test
    void concurrentConfirmationAndReplayPersistExactlyOneFixtureOrder() throws Exception {
        Membership actor = member();
        Quote quote = service.quote(actor, Provider.FOOD, Scenario.SUCCESS);
        assertThat(quote.address()).contains("Fictional Lane");
        assertThat(quote.paymentMethod()).isEqualTo("CASH");
        assertThat(quote.items()).hasSize(2);
        assertThat(quote.fees()).extracting(Fee::amountPaise).containsExactly(56_000L, 3_500L, 3_000L, -1_000L);
        assertThat(quote.totalPaise()).isEqualTo(61_500);
        ConfirmRequest request = confirm(quote);
        var start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> { start.await(); return service.confirm(actor, request); });
            var second = workers.submit(() -> { start.await(); return service.confirm(actor, request); });
            start.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS).state()).isIn(State.SUBMITTING, State.CONFIRMED);
            assertThat(second.get(10, TimeUnit.SECONDS).state()).isIn(State.SUBMITTING, State.CONFIRMED);
        }

        Attempt terminal = service.status(actor, quote.quoteId());
        assertThat(terminal.state()).isEqualTo(State.CONFIRMED);
        assertThat(terminal.orders()).extracting(Order::reference).containsExactly("SIM-FOOD-" + quote.quoteId());
        assertThat(service.confirm(actor, request)).isEqualTo(terminal);
        assertThat(receiptCount(quote)).isOne();
        assertFailure(() -> service.confirm(actor, confirm(quote)), HttpStatus.CONFLICT);

        Quote fresh = service.quote(actor, Provider.FOOD, Scenario.SUCCESS);
        assertFailure(() -> service.confirm(actor, new ConfirmRequest(
            fresh.quoteId(), fresh.version(), true, request.idempotencyKey())), HttpStatus.CONFLICT);
        assertThat(receiptCount(fresh)).isZero();
    }

    @Test
    void authorizationBeforeTheFirstSubmitCannotBeReplacedByAQuoteId() {
        Membership actor = member();
        Quote quote = service.quote(actor, Provider.FOOD, Scenario.SUCCESS);
        assertFailure(() -> service.status(member(), quote.quoteId()), HttpStatus.NOT_FOUND);
        assertFailure(() -> service.confirm(actor, new ConfirmRequest(
            quote.quoteId(), quote.version(), false, UUID.randomUUID())), HttpStatus.BAD_REQUEST);
        assertFailure(() -> service.confirm(actor, new ConfirmRequest(
            quote.quoteId(), UUID.randomUUID(), true, UUID.randomUUID())), HttpStatus.CONFLICT);
        assertThat(service.status(actor, quote.quoteId()).state()).isEqualTo(State.OPEN);
        assertThat(receiptCount(quote)).isZero();
    }

    @Test
    void priceAddressAndExpiryChangesRequireFreshReviewWithoutSubmitting() {
        Membership actor = member();
        for (Provider provider : Provider.values()) {
            for (Scenario scenario : List.of(Scenario.PRICE_CHANGED, Scenario.ADDRESS_CHANGED)) {
                Quote quote = service.quote(actor, provider, scenario);
                ConfirmRequest key = confirm(quote);
                Attempt changed = service.confirm(actor, key);
                assertThat(changed.state()).isEqualTo(State.REVIEW_REQUIRED);
                assertThat(changed.canReconcile()).isFalse();
                assertThat(service.confirm(actor, key)).isEqualTo(changed);
                assertThat(receiptCount(quote)).isZero();
            }
        }
        Quote expired = service.quote(actor, Provider.FOOD, Scenario.SUCCESS);
        sql.update("""
            UPDATE swiggy_checkout_rehearsals
               SET created_at = now() - interval '10 minutes', expires_at = now() - interval '5 minutes'
             WHERE id = ?
            """, expired.quoteId());
        Attempt declined = service.confirm(actor, confirm(expired));
        assertThat(declined.state()).isEqualTo(State.REVIEW_REQUIRED);
        assertThat(declined.detail()).contains("expired");
        assertThat(receiptCount(expired)).isZero();
    }

    @Test
    void reconcilesLostResponseOnlyWhenExactFixtureReceiptWasCommitted() {
        Membership actor = member();
        for (Provider provider : Provider.values()) {
            Quote accepted = service.quote(actor, provider, Scenario.TIMEOUT_RECOVERABLE);
            ConfirmRequest request = confirm(accepted);
            Attempt lost = service.confirm(actor, request);
            assertThat(lost.state()).isEqualTo(State.UNKNOWN);
            assertThat(lost.canReconcile()).isTrue();
            assertThat(service.confirm(actor, request)).isEqualTo(lost);
            assertThat(receiptCount(accepted)).isOne();
            Attempt found = service.reconcile(actor, accepted.quoteId());
            assertThat(found.state()).isEqualTo(State.CONFIRMED);
            assertThat(found.orders().getFirst().reference()).contains(accepted.quoteId().toString());
            assertThat(service.confirm(actor, request)).isEqualTo(found);
            assertThat(receiptCount(accepted)).isOne();
        }

        Quote unknown = service.quote(actor, Provider.INSTAMART, Scenario.TIMEOUT_UNKNOWN);
        ConfirmRequest request = confirm(unknown);
        Attempt lost = service.confirm(actor, request);
        assertThat(service.reconcile(actor, unknown.quoteId())).isEqualTo(lost);
        assertThat(service.confirm(actor, request).state()).isEqualTo(State.UNKNOWN);
        assertThat(receiptCount(unknown)).isZero();

        Quote interrupted = service.quote(actor, Provider.FOOD, Scenario.TIMEOUT_RECOVERABLE);
        ConfirmRequest reserved = confirm(interrupted);
        sql.update("""
            UPDATE swiggy_checkout_rehearsals SET state = 'SUBMITTING', idempotency_key = ?,
                submitted_at = now() - interval '2 minutes' WHERE id = ?
            """, reserved.idempotencyKey(), interrupted.quoteId());
        assertThat(service.reconcile(actor, interrupted.quoteId()).state()).isEqualTo(State.UNKNOWN);
        assertThat(service.confirm(actor, reserved).state()).isEqualTo(State.UNKNOWN);
        assertThat(receiptCount(interrupted)).isZero();
    }

    @Test
    void partialMultiStoreResultRemainsTerminalAndUnavailableCashBlocksQuote() {
        Membership actor = member();
        Quote quote = service.quote(actor, Provider.INSTAMART, Scenario.PARTIAL);
        assertThat(quote.items()).extracting(Item::store).containsExactly("Fixture market A", "Fixture market B");
        assertThat(quote.totalPaise()).isEqualTo(29_800);
        ConfirmRequest key = confirm(quote);
        Attempt result = service.confirm(actor, key);
        assertThat(result.state()).isEqualTo(State.PARTIAL);
        assertThat(result.orders()).extracting(Order::state).containsExactly(OrderState.CONFIRMED, OrderState.FAILED);
        assertThat(result.canReconcile()).isFalse();
        assertThat(service.reconcile(actor, quote.quoteId())).isEqualTo(result);
        assertThat(service.confirm(actor, key)).isEqualTo(result);
        assertThat(receiptCount(quote)).isOne();
        assertFailure(() -> service.quote(actor, Provider.FOOD, Scenario.PARTIAL), HttpStatus.BAD_REQUEST);
        assertFailure(() -> service.quote(actor, Provider.INSTAMART, Scenario.CASH_UNAVAILABLE), HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @Test
    void httpRequiresCsrfAndCurrentAccountHouseholdButNeverEnablesLivePlacement() throws Exception {
        http.perform(get(API + "/status"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false))
            .andExpect(jsonPath("$.livePlacementAvailable").value(false));
        var initial = http.perform(get("/api/account/session")).andExpect(status().isOk()).andReturn();
        var anonymous = (MockHttpSession) initial.getRequest().getSession(false);
        String xsrf = initial.getResponse().getCookie("XSRF-TOKEN").getValue();
        var registered = http.perform(post("/api/account/register").session(anonymous).header(CSRF, xsrf)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", UUID.randomUUID() + "@example.test",
                "displayName", "Checkout operator", "password", "fixture-long-password"))))
            .andExpect(status().isOk()).andReturn();
        var signed = (MockHttpSession) registered.getRequest().getSession(false);
        String signedToken = registered.getResponse().getCookie("XSRF-TOKEN").getValue();
        var created = http.perform(post("/api/households").session(signed).header(CSRF, signedToken)
            .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Checkout home\"}"))
            .andExpect(status().isOk()).andReturn();
        String house = json.readTree(created.getResponse().getContentAsString()).path("activeHouseholdId").textValue();
        http.perform(get(API + "/status").session(signed).header(HOUSEHOLD, house))
            .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(true))
            .andExpect(jsonPath("$.livePlacementAvailable").value(false));

        String quote = "{\"server\":\"food\",\"scenario\":\"SUCCESS\"}";
        http.perform(post(API + "/quote").session(signed).header(HOUSEHOLD, house)
            .contentType(MediaType.APPLICATION_JSON).content(quote)).andExpect(status().isForbidden());
        http.perform(post(API + "/quote").session(signed).header(HOUSEHOLD, UUID.randomUUID()).header(CSRF, signedToken)
            .contentType(MediaType.APPLICATION_JSON).content(quote)).andExpect(status().isConflict());
        http.perform(post(API + "/quote").session(signed).header(HOUSEHOLD, house).header(CSRF, signedToken)
            .contentType(MediaType.APPLICATION_JSON).content(quote))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalPaise").value(61500));
    }

    private Membership member() {
        UUID actor = UUID.randomUUID();
        UUID household = UUID.randomUUID();
        sql.update("INSERT INTO app_users (id, email, display_name) VALUES (?, ?, 'Fixture member')",
                actor, actor + "@example.test");
        sql.update("INSERT INTO households (id, name) VALUES (?, 'Fixture home')", household);
        sql.update("INSERT INTO household_members (household_id, user_id, role) VALUES (?, ?, 'OWNER')", household, actor);
        return new Membership(actor, household, "OWNER");
    }

    private static ConfirmRequest confirm(Quote quote) {
        return new ConfirmRequest(quote.quoteId(), quote.version(), true, UUID.randomUUID());
    }

    private int receiptCount(Quote quote) {
        return sql.queryForObject("SELECT count(*) FROM swiggy_checkout_fixture_receipts WHERE rehearsal_id = ?",
                Integer.class, quote.quoteId());
    }

    private static void assertFailure(Runnable request, HttpStatus expected) {
        assertThatThrownBy(request::run).isInstanceOfSatisfying(ResponseStatusException.class,
            failure -> assertThat(failure.getStatusCode()).isEqualTo(expected));
    }
}
