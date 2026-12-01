package com.intellicart.household;

import static com.intellicart.household.HouseholdModels.*;

import com.intellicart.household.HouseholdAccess.Membership;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("postgres")
class HouseholdService {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    HouseholdService(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional
    UUID create(UUID userId, String name) {
        lockUser(userId);
        requireHouseholdCapacity(userId);
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO households (id, name) VALUES (?, ?)", id, name.strip());
        jdbc.update("INSERT INTO household_members (household_id, user_id, role) VALUES (?, ?, 'OWNER')", id, userId);
        audit(id, userId, "HOUSEHOLD_CREATED", id);
        return id;
    }

    List<MemberView> members(UUID id) {
        return jdbc.query("""
            SELECT u.id, u.display_name, m.role
              FROM household_members m JOIN app_users u ON u.id = m.user_id
             WHERE m.household_id = ? ORDER BY lower(u.display_name), u.id
            """, (rs, row) -> new MemberView(rs.getObject("id", UUID.class), rs.getString("display_name"),
            rs.getString("role")), id);
    }

    @Transactional
    IssuedInvite invite(Membership issuer, String requestedEmail) {
        UUID householdId = issuer.householdId();
        String email = requestedEmail.strip().toLowerCase(Locale.ROOT);
        jdbc.queryForObject("SELECT id FROM households WHERE id = ? FOR NO KEY UPDATE", UUID.class, householdId);
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM household_members m JOIN app_users u ON u.id = m.user_id
                            WHERE m.household_id = ? AND lower(u.email) = ?)
            """, Boolean.class, householdId, email))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This email already belongs to a household member.");
        }
        Instant now = clock.instant();
        jdbc.update("DELETE FROM household_invitations WHERE household_id = ? AND expires_at < ?",
            householdId, utc(now.minus(30, ChronoUnit.DAYS)));
        Integer recent = jdbc.queryForObject("SELECT count(*) FROM household_invitations WHERE household_id = ?",
            Integer.class, householdId);
        if (recent != null && recent >= 300) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "The household invitation limit was reached.");
        }
        jdbc.update("""
            UPDATE household_invitations SET revoked_at = ?
             WHERE household_id = ? AND email = ? AND accepted_at IS NULL AND revoked_at IS NULL
            """, utc(now), householdId, email);
        byte[] entropy = new byte[32];
        random.nextBytes(entropy);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(entropy);
        Instant expires = now.plus(72, ChronoUnit.HOURS);
        jdbc.update("""
            INSERT INTO household_invitations (token_digest, household_id, email, created_by, created_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?)
            """, digest(token), householdId, email, issuer.userId(), utc(now), utc(expires));
        audit(householdId, issuer.userId(), "HOUSEHOLD_INVITED", householdId);
        return new IssuedInvite(token, expires, email);
    }

    @Transactional
    UUID accept(UUID userId, String token) {
        lockUser(userId);
        String email = jdbc.queryForObject("SELECT lower(email) FROM app_users WHERE id = ?", String.class, userId);
        String hash = digest(token);
        Instant now = clock.instant();
        UUID householdId = jdbc.query("""
            SELECT household_id FROM household_invitations
             WHERE token_digest = ? AND email = ? AND expires_at > ? AND accepted_at IS NULL AND revoked_at IS NULL
             FOR UPDATE
            """, (rs, row) -> rs.getObject("household_id", UUID.class), hash, email, utc(now))
            .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                "This invitation is invalid or expired."));
        if (!Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM household_members WHERE household_id = ? AND user_id = ?)
            """, Boolean.class, householdId, userId))) {
            requireHouseholdCapacity(userId);
            jdbc.update("""
                INSERT INTO household_members (household_id, user_id, role) VALUES (?, ?, 'MEMBER')
                """, householdId, userId);
        }
        jdbc.update("UPDATE household_invitations SET accepted_at = ?, accepted_by = ? WHERE token_digest = ?",
            utc(now), userId, hash);
        audit(householdId, userId, "HOUSEHOLD_JOINED", householdId);
        return householdId;
    }

    private void lockUser(UUID userId) {
        if (jdbc.query("SELECT id FROM app_users WHERE id = ? FOR NO KEY UPDATE",
            (rs, row) -> rs.getObject("id", UUID.class), userId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sign in to use your household workspace.");
        }
    }

    private void requireHouseholdCapacity(UUID userId) {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM household_members WHERE user_id = ?", Integer.class, userId);
        if (count != null && count >= 25) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An account can belong to at most 25 households.");
        }
    }

    private void audit(UUID household, UUID actor, String event, UUID subject) {
        jdbc.update("INSERT INTO audit_events (id, household_id, actor_id, event_type, subject_id) VALUES (?, ?, ?, ?, ?)",
            UUID.randomUUID(), household, actor, event, subject);
    }

    private static OffsetDateTime utc(Instant now) {
        return now.atOffset(ZoneOffset.UTC);
    }

    private static String digest(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime.", impossible);
        }
    }
}
