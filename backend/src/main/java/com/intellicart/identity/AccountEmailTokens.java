package com.intellicart.identity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Component
@Profile("postgres")
class AccountEmailTokens {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    AccountEmailTokens(JdbcTemplate jdbc, TransactionTemplate transactions, Clock clock) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.clock = clock;
    }

    Issued issue(String email, Purpose purpose) {
        return transactions.execute(state -> {
            var mailbox = jdbc.query("""
                SELECT id, email, email_verified_at FROM app_users WHERE lower(email) = ? FOR NO KEY UPDATE
                """, (rs, row) -> new Mailbox(rs.getObject("id", UUID.class), rs.getString("email"),
                    rs.getTimestamp("email_verified_at") != null), email).stream().findFirst().orElse(null);
            if (mailbox == null || purpose == Purpose.VERIFY_EMAIL && mailbox.verified()) {
                return null;
            }

            Instant now = clock.instant();
            boolean recent = Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM account_email_tokens WHERE user_id = ? AND purpose = ?
                      AND revoked_at IS NULL AND issued_at > ?
                )
                """, Boolean.class, mailbox.id(), purpose.name(), utc(now.minusSeconds(60))));
            if (recent) {
                return null;
            }

            jdbc.update("DELETE FROM account_email_tokens WHERE user_id = ? AND expires_at < ?", mailbox.id(),
                utc(now.minus(Duration.ofDays(1))));
            jdbc.update("""
                UPDATE account_email_tokens SET revoked_at = ?
                 WHERE user_id = ? AND purpose = ? AND consumed_at IS NULL AND revoked_at IS NULL
                """, utc(now), mailbox.id(), purpose.name());
            byte[] entropy = new byte[32];
            random.nextBytes(entropy);
            String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(entropy);
            String digest = digest(raw);
            jdbc.update("""
                INSERT INTO account_email_tokens (token_digest, user_id, purpose, issued_at, expires_at)
                    VALUES (?, ?, ?, ?, ?)
                """, digest, mailbox.id(), purpose.name(), utc(now), utc(now.plus(purpose.lifetime)));
            return new Issued(mailbox.email(), raw, digest);
        });
    }

    UUID candidate(String raw, Purpose purpose) {
        return jdbc.query("""
            SELECT user_id FROM account_email_tokens
             WHERE token_digest = ? AND purpose = ? AND expires_at > ?
               AND consumed_at IS NULL AND revoked_at IS NULL
            """, (rs, row) -> rs.getObject("user_id", UUID.class), digest(raw), purpose.name(), utc(clock.instant()))
            .stream().findFirst().orElseThrow(AccountEmailTokens::invalidLink);
    }

    void consume(String raw, UUID expected, Purpose purpose, BiConsumer<UUID, OffsetDateTime> action) {
        String digest = digest(raw);
        transactions.executeWithoutResult(state -> {
            if (jdbc.queryForList("SELECT id FROM app_users WHERE id = ? FOR NO KEY UPDATE", UUID.class, expected).isEmpty()) {
                throw invalidLink();
            }
            OffsetDateTime now = utc(clock.instant());
            int changed = jdbc.update("""
                UPDATE account_email_tokens SET consumed_at = ?
                 WHERE token_digest = ? AND user_id = ? AND purpose = ? AND expires_at > ?
                   AND consumed_at IS NULL AND revoked_at IS NULL
                """, now, digest, expected, purpose.name(), now);
            if (changed != 1) {
                throw invalidLink();
            }
            action.accept(expected, now);
        });
    }

    void invalidateOutstanding(UUID userId, OffsetDateTime when) {
        jdbc.update("""
            UPDATE account_email_tokens SET revoked_at = ?
             WHERE user_id = ? AND consumed_at IS NULL AND revoked_at IS NULL
            """, when, userId);
    }

    void deliveryFailed(String digest) {
        jdbc.update("""
            UPDATE account_email_tokens SET revoked_at = ?
             WHERE token_digest = ? AND consumed_at IS NULL AND revoked_at IS NULL
            """, utc(clock.instant()), digest);
    }

    private static ResponseStatusException invalidLink() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "This email link is invalid or expired. Request a fresh link.");
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static String digest(String raw) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime.", unavailable);
        }
    }

    enum Purpose {
        VERIFY_EMAIL(Duration.ofHours(24), "/verify-email", "Verify your IntelliCart email"),
        RESET_PASSWORD(Duration.ofMinutes(30), "/recover-password", "Reset your IntelliCart password");

        final Duration lifetime;
        final String path;
        final String subject;

        Purpose(Duration lifetime, String path, String subject) {
            this.lifetime = lifetime;
            this.path = path;
            this.subject = subject;
        }
    }

    record Issued(String email, String raw, String digest) {
        @Override
        public String toString() {
            return "Issued[email=<redacted>, token=<redacted>]";
        }
    }

    private record Mailbox(UUID id, String email, boolean verified) {}
}
