package com.intellicart.identity;

import static com.intellicart.identity.AccountModels.*;

import com.intellicart.household.HouseholdAccess;
import jakarta.servlet.http.HttpSession;
import java.sql.Types;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("postgres")
public class AccountService {
    private final JdbcTemplate jdbc;
    private final HouseholdAccess access;
    private final AccountSessionGuard sessions;
    private final AccountEmailSettings settings;
    private final Pbkdf2PasswordEncoder passwords = new Pbkdf2PasswordEncoder("", 16, 600_000,
        Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256);
    private final String dummyHash = passwords.encode(UUID.randomUUID().toString());

    AccountService(JdbcTemplate jdbc, HouseholdAccess access, AccountSessionGuard sessions, AccountEmailSettings settings) {
        this.jdbc = jdbc;
        this.access = access;
        this.sessions = sessions;
        this.settings = settings;
    }

    SignedAccount register(Registration form) {
        var user = new User(UUID.randomUUID(), normalizeEmail(form.email()), form.displayName().strip(), false);
        String stored = hashPassword(form.password());
        try {
            jdbc.update("INSERT INTO app_users (id, email, display_name, password_hash) VALUES (?, ?, ?, ?)",
                user.id(), user.email(), user.displayName(), stored);
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This email is already registered.");
        }
        return new SignedAccount(user, 0);
    }

    SignedAccount authenticate(Login form) {
        var candidate = jdbc.query("""
            SELECT id, email, display_name, email_verified_at, session_version, password_hash
              FROM app_users WHERE lower(email) = ?
            """, (rs, row) -> new Credentials(new SignedAccount(AccountSessionGuard.readUser(rs),
                rs.getLong("session_version")), rs.getString("password_hash")), normalizeEmail(form.email()))
            .stream().findFirst().orElse(null);
        boolean hasLocalPassword = candidate != null && candidate.hash() != null;
        boolean validPassword = passwords.matches(form.password(), hasLocalPassword ? candidate.hash() : dummyHash);
        if (!hasLocalPassword || !validPassword) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Email or password is incorrect.");
        }
        return candidate.account();
    }

    String hashPassword(String raw) {
        return passwords.encode(raw);
    }

    public SessionView view(HttpSession session) {
        User user = sessions.user(session);
        boolean required = settings.verificationRequired();
        boolean delivering = settings.deliveryEnabled();
        if (user == null) {
            return SessionView.unsigned(true, required, delivering);
        }
        if (required && !user.emailVerified()) {
            return new SessionView(true, user, List.of(), null, required, delivering);
        }
        var households = access.list(user.id());
        UUID requested = AccountSession.householdId(session);
        UUID active = households.stream().anyMatch(item -> item.id().equals(requested)) ? requested
            : households.isEmpty() ? null : households.getFirst().id();
        if (!Objects.equals(requested, active)) {
            AccountSession.selectHousehold(session, active);
        }
        return new SessionView(true, user, households, active, required, delivering);
    }

    public Preferences preferences(UUID userId) {
        return jdbc.query("""
            SELECT vegetarian, excluded_allergens, max_prep_minutes FROM user_preferences WHERE user_id = ?
            """, (rs, row) -> {
                var allergens = rs.getArray("excluded_allergens");
                try {
                    return new Preferences(rs.getBoolean("vegetarian"), List.of((String[]) allergens.getArray()),
                        rs.getObject("max_prep_minutes", Integer.class));
                } finally {
                    allergens.free();
                }
            }, userId).stream().findFirst().orElseGet(Preferences::defaults);
    }

    Preferences savePreferences(UUID userId, Preferences body) {
        Preferences saved = body.normalized();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                INSERT INTO user_preferences (user_id, vegetarian, excluded_allergens, max_prep_minutes)
                     VALUES (?, ?, ?, ?)
                ON CONFLICT (user_id) DO UPDATE
                   SET vegetarian = excluded.vegetarian, excluded_allergens = excluded.excluded_allergens,
                       max_prep_minutes = excluded.max_prep_minutes
                """);
            statement.setObject(1, userId);
            statement.setBoolean(2, saved.vegetarian());
            statement.setArray(3, connection.createArrayOf("text", saved.excludedAllergens().toArray(String[]::new)));
            statement.setObject(4, saved.maxPrepMinutes(), Types.SMALLINT);
            return statement;
        });
        return saved;
    }

    PersonalExport export(User user) {
        return new PersonalExport(user, preferences(user.id()), access.list(user.id()));
    }

    static String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private record Credentials(SignedAccount account, String hash) {}
}
