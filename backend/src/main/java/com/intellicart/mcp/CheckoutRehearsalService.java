package com.intellicart.mcp;

import static com.intellicart.mcp.CheckoutRehearsalModels.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.intellicart.household.HouseholdAccess.Membership;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("postgres")
final class CheckoutRehearsalService {
    private static final Duration QUOTE_LIFETIME = Duration.ofMinutes(5);
    private static final Duration SUBMISSION_TIMEOUT = Duration.ofMinutes(1);

    private final JdbcClient sql;
    private final ObjectMapper json;
    private final Clock clock;
    private final TransactionTemplate transactions;
    private final CheckoutProviderContract provider;

    CheckoutRehearsalService(JdbcClient sql, ObjectMapper json, Clock clock,
            PlatformTransactionManager manager, CheckoutFixtureWire fixture) {
        this.sql = sql;
        this.json = json;
        this.clock = clock;
        this.transactions = new TransactionTemplate(manager);
        this.provider = new CheckoutProviderContract(fixture);
    }

    Quote quote(Membership member, Provider service, Scenario scenario) {
        if (scenario == Scenario.PARTIAL && service != Provider.INSTAMART) {
            throw problem(HttpStatus.BAD_REQUEST, "The partial-store scenario is available for Instamart.");
        }
        UUID id = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        Instant created = clock.instant();
        Instant deadline = created.plus(QUOTE_LIFETIME);
        Snapshot snapshot = provider.read(service, scenario, id, false);
        transactions.executeWithoutResult(transaction -> {
            lockHousehold(member);
            long recent = sql.sql("""
                SELECT count(*) FROM swiggy_checkout_rehearsals
                WHERE household_id = :household AND user_id = :actor AND created_at >= :recent
                """).param("household", member.householdId()).param("actor", member.userId())
                .param("recent", date(created.minusSeconds(60))).query(Long.class).single();
            if (recent >= 20) throw problem(HttpStatus.TOO_MANY_REQUESTS, "Wait a minute before preparing another rehearsal.");
            sql.sql("""
                INSERT INTO swiggy_checkout_rehearsals (id, household_id, user_id, version, provider, scenario,
                    snapshot, fingerprint, created_at, expires_at, state)
                VALUES (:id, :household, :actor, :version, :provider, :scenario, CAST(:quote AS jsonb),
                    :fingerprint, :created, :expires, 'OPEN')
                """).param("id", id).param("household", member.householdId()).param("actor", member.userId())
                .param("version", version).param("provider", service.id).param("scenario", scenario.name())
                .param("quote", encode(snapshot)).param("fingerprint", fingerprint(snapshot))
                .param("created", date(created)).param("expires", date(deadline)).update();
        });
        return snapshot.quote(id, version, service, scenario, deadline);
    }

    Attempt confirm(Membership member, ConfirmRequest request) {
        if (!request.confirmed()) {
            throw problem(HttpStatus.BAD_REQUEST, "Explicitly approve the displayed quote before submitting.");
        }
        var reservation = transactions.execute(transaction -> reserve(member, request));
        if (reservation == null) throw new IllegalStateException("Checkout reservation unavailable.");
        if (reservation.replay() != null) return reservation.replay();
        var record = reservation.record();
        Attempt result;
        try {
            Snapshot current = provider.read(record.provider(), record.scenario(), record.id(), true);
            if (!record.fingerprint().equals(fingerprint(current)) || !clock.instant().isBefore(record.expiresAt())) {
                result = state(record.id(), State.REVIEW_REQUIRED, "Cart, price, delivery or payment details changed. Prepare and approve a new quote.", false);
            } else {
                // Fixture transport is the only initializer. The recorded reservation is committed before this one submission.
                result = submit(record, current);
            }
        } catch (SwiggyFailure | ResponseStatusException rejectedQuote) {
            result = state(record.id(), State.REVIEW_REQUIRED, "The authoritative quote could not be revalidated. Prepare a new quote.", false);
        }
        finish(member, result, State.SUBMITTING);
        return status(member, record.id());
    }

    Attempt status(Membership member, UUID id) {
        var record = get(member, id, false);
        if (record.state() == State.SUBMITTING && !clock.instant().isBefore(record.submittedAt().plus(SUBMISSION_TIMEOUT))) {
            finish(member, unknown(id), State.SUBMITTING);
            record = get(member, id, false);
        }
        return view(record);
    }

    Attempt reconcile(Membership member, UUID id) {
        Attempt current = status(member, id);
        if (current.state() != State.UNKNOWN) return current;
        var record = get(member, id, false);
        Attempt result;
        try {
            result = provider.reconcile(record.provider(), record.scenario(), id, record.snapshot(),
                CheckoutFixtureWire.orderReference(record.provider(), id));
        } catch (SwiggyFailure | CheckoutRehearsalWire.LostResponse unavailable) {
            return current;
        }
        if (result.state() == State.CONFIRMED) finish(member, result, State.UNKNOWN);
        return status(member, id);
    }

    private Reservation reserve(Membership member, ConfirmRequest request) {
        lockHousehold(member);
        var record = get(member, request.quoteId(), true);
        if (!record.version().equals(request.version())) {
            throw problem(HttpStatus.CONFLICT, "The rehearsal quote changed. Review it again.");
        }
        if (record.state() != State.OPEN) {
            if (!request.idempotencyKey().equals(record.key())) {
                throw problem(HttpStatus.CONFLICT, "This rehearsal quote was already used.");
            }
            return new Reservation(record, view(record));
        }
        boolean reused = sql.sql("""
            SELECT EXISTS(SELECT 1 FROM swiggy_checkout_rehearsals
                WHERE household_id = :household AND user_id = :actor AND idempotency_key = :key)
            """).param("household", member.householdId()).param("actor", member.userId())
            .param("key", request.idempotencyKey()).query(Boolean.class).single();
        if (reused) throw problem(HttpStatus.CONFLICT, "That operation belongs to another rehearsal quote.");
        Instant claimed = clock.instant();
        sql.sql("""
            UPDATE swiggy_checkout_rehearsals SET state = 'SUBMITTING', idempotency_key = :key, submitted_at = :sent
            WHERE id = :id AND household_id = :household AND user_id = :actor AND state = 'OPEN'
            """).param("key", request.idempotencyKey()).param("sent", date(claimed)).param("id", record.id())
            .param("household", member.householdId()).param("actor", member.userId()).update();
        if (!claimed.isBefore(record.expiresAt())) {
            Attempt expired = state(record.id(), State.REVIEW_REQUIRED, "This rehearsal quote expired. Prepare and approve a fresh quote.", false);
            finish(member, expired, State.SUBMITTING);
            return new Reservation(record, expired);
        }
        return new Reservation(record, null);
    }

    private Attempt submit(Saved record, Snapshot current) {
        try {
            return provider.place(record.provider(), record.scenario(), record.id(), current);
        } catch (CheckoutRehearsalWire.LostResponse | SwiggyFailure | ResponseStatusException ambiguous) {
            return unknown(record.id());
        }
    }

    private Saved get(Membership member, UUID id, boolean lock) {
        return sql.sql("""
            SELECT id, version, provider, scenario, snapshot::text, fingerprint, expires_at,
                state, idempotency_key, submitted_at, outcome::text
            FROM swiggy_checkout_rehearsals WHERE id = :id AND household_id = :household AND user_id = :actor
            """ + (lock ? " FOR UPDATE" : "")).param("id", id).param("household", member.householdId())
            .param("actor", member.userId()).query((row, index) -> read(row)).optional()
            .orElseThrow(() -> problem(HttpStatus.NOT_FOUND, "Rehearsal quote not found."));
    }

    private void finish(Membership member, Attempt attempt, State expected) {
        sql.sql("""
            UPDATE swiggy_checkout_rehearsals SET state = :state, outcome = CAST(:outcome AS jsonb)
            WHERE id = :id AND household_id = :household AND user_id = :actor AND state = :expected
            """).param("state", attempt.state().name()).param("outcome", encode(attempt))
            .param("id", attempt.quoteId()).param("household", member.householdId())
            .param("actor", member.userId()).param("expected", expected.name()).update();
    }

    private void lockHousehold(Membership member) {
        sql.sql("SELECT id FROM households WHERE id = :household FOR UPDATE")
            .param("household", member.householdId()).query(UUID.class).single();
    }

    private Saved read(ResultSet row) throws SQLException {
        String outcome = row.getString("outcome");
        var submitted = row.getObject("submitted_at", OffsetDateTime.class);
        return new Saved(row.getObject("id", UUID.class), row.getObject("version", UUID.class),
            Provider.parse(row.getString("provider")), Scenario.valueOf(row.getString("scenario")),
            decode(row.getString("snapshot"), Snapshot.class), row.getString("fingerprint"),
            row.getObject("expires_at", OffsetDateTime.class).toInstant(), State.valueOf(row.getString("state")),
            row.getObject("idempotency_key", UUID.class), submitted == null ? null : submitted.toInstant(),
            outcome == null ? null : decode(outcome, Attempt.class));
    }

    private Attempt view(Saved record) {
        if (record.outcome() != null) return record.outcome();
        String detail = record.state() == State.SUBMITTING ? "The simulated checkout is awaiting a result." : "The quote has not been submitted.";
        return state(record.id(), record.state(), detail, false);
    }

    private static Attempt unknown(UUID id) {
        return state(id, State.UNKNOWN, "The rehearsal outcome is unconfirmed. Check fixture history without submitting again.", true);
    }

    private static Attempt state(UUID id, State state, String detail, boolean reconcile) {
        return new Attempt(id, state, detail, List.of(), reconcile, true);
    }

    private String fingerprint(Snapshot snapshot) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(snapshot)));
        } catch (NoSuchAlgorithmException | JsonProcessingException failure) {
            throw new IllegalStateException("Checkout quote fingerprint unavailable.", failure);
        }
    }

    private String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Could not store the rehearsal.", failure);
        }
    }

    private <T> T decode(String value, Class<T> type) {
        try {
            return json.readValue(value, type);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Could not load the rehearsal.", failure);
        }
    }

    private static OffsetDateTime date(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static ResponseStatusException problem(HttpStatus status, String detail) {
        return new ResponseStatusException(status, detail);
    }

    private record Saved(UUID id, UUID version, Provider provider, Scenario scenario, Snapshot snapshot, String fingerprint,
        Instant expiresAt, State state, UUID key, Instant submittedAt, Attempt outcome) {}
    private record Reservation(Saved record, Attempt replay) {}
}
