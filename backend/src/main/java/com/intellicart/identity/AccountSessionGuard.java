package com.intellicart.identity;

import static com.intellicart.identity.AccountModels.User;

import jakarta.servlet.http.HttpSession;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
@Profile("postgres")
public class AccountSessionGuard {
    private final JdbcTemplate jdbc;
    private final AccountEmailSettings settings;

    AccountSessionGuard(JdbcTemplate jdbc, AccountEmailSettings settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    User user(HttpSession session) {
        var principal = AccountSession.principal(session);
        if (principal == null) {
            return null;
        }
        return jdbc.query("""
            SELECT id, email, display_name, email_verified_at FROM app_users
             WHERE id = ? AND session_version = ?
            """, (rs, index) -> readUser(rs), principal.userId(), principal.version())
            .stream().findFirst().orElse(null);
    }

    User requireUser(HttpSession session) {
        User user = user(session);
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sign in to use your account.");
        }
        return user;
    }

    public User requireWorkspaceUser(HttpSession session) {
        User user = requireUser(session);
        if (settings.verificationRequired() && !user.emailVerified()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Verify the email address on your account first.");
        }
        return user;
    }

    public boolean permitsHostedProvider(HttpSession session) {
        User user = user(session);
        return user != null && user.emailVerified();
    }

    public boolean permitsOptionalProvider(HttpSession session) {
        if (!AccountSession.attached(session)) {
            return true;
        }
        User user = user(session);
        return user != null && user.emailVerified();
    }

    static User readUser(ResultSet rs) throws SQLException {
        return new User(rs.getObject("id", UUID.class), rs.getString("email"), rs.getString("display_name"),
            rs.getTimestamp("email_verified_at") != null);
    }
}
