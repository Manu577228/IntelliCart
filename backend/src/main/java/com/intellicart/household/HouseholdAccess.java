package com.intellicart.household;

import com.intellicart.identity.AccountSession;
import com.intellicart.identity.AccountSessionGuard;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
@Profile("postgres")
public class HouseholdAccess {
    private final JdbcTemplate jdbc;
    private final AccountSessionGuard sessions;

    public HouseholdAccess(JdbcTemplate jdbc, AccountSessionGuard sessions) {
        this.jdbc = jdbc;
        this.sessions = sessions;
    }

    public UUID requireUser(HttpSession session) {
        return sessions.requireWorkspaceUser(session).id();
    }

    public Membership requireActive(HttpSession session) {
        UUID user = requireUser(session);
        UUID active = AccountSession.householdId(session);
        if (active == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Select a household first.");
        }
        return requireMember(user, active);
    }

    public Membership requireMember(HttpSession session, UUID householdId) {
        return requireMember(requireUser(session), householdId);
    }

    private Membership requireMember(UUID userId, UUID householdId) {
        return jdbc.query("SELECT role FROM household_members WHERE household_id = ? AND user_id = ?",
            (rs, row) -> new Membership(userId, householdId, rs.getString("role")), householdId, userId)
            .stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Household not found."));
    }

    public Membership requireManager(HttpSession session, UUID householdId) {
        Membership membership = requireMember(session, householdId);
        if (!membership.role().equals("OWNER") && !membership.role().equals("MANAGER")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only household owners and managers can invite members.");
        }
        return membership;
    }

    public List<HouseholdSummary> list(UUID userId) {
        return jdbc.query("""
            SELECT h.id, h.name, m.role FROM household_members m JOIN households h ON h.id = m.household_id
            WHERE m.user_id = ? ORDER BY lower(h.name), h.id
            """, (rs, row) -> new HouseholdSummary(rs.getObject("id", UUID.class), rs.getString("name"),
            rs.getString("role")), userId);
    }

    public record Membership(UUID userId, UUID householdId, String role) {}

    public record HouseholdSummary(UUID id, String name, String role) {}
}
