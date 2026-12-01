package com.intellicart.identity;

import static com.intellicart.identity.AccountEmailTokens.Purpose.RESET_PASSWORD;
import static com.intellicart.identity.AccountEmailTokens.Purpose.VERIFY_EMAIL;

import jakarta.annotation.PreDestroy;
import jakarta.mail.MessagingException;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
@Profile("postgres")
class AccountEmailActions {
    private static final Logger LOG = LoggerFactory.getLogger(AccountEmailActions.class);

    private final AccountEmailSettings settings;
    private final AccountEmailTokens tokens;
    private final AccountSmtp mail;
    private final AccountService accounts;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ThreadPoolExecutor sender = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(32), Thread.ofPlatform().daemon(true).name("account-email-", 0).factory());

    private final Map<DispatchKey, Integer> dispatches = new HashMap<>();
    private Instant windowStart = Instant.MIN;
    private int dispatched;
    private int completions;

    AccountEmailActions(AccountEmailSettings settings, AccountEmailTokens tokens, AccountSmtp mail,
                        AccountService accounts, JdbcTemplate jdbc, Clock clock) {
        this.settings = settings;
        this.tokens = tokens;
        this.mail = mail;
        this.accounts = accounts;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    void requestVerification(String email) {
        dispatch(email, VERIFY_EMAIL);
    }

    void requestPasswordReset(String email) {
        dispatch(email, RESET_PASSWORD);
    }

    void verify(String raw, UUID signedInUser) {
        countCompletion();
        UUID candidate = tokens.candidate(raw, VERIFY_EMAIL);
        requireMatchingUser(signedInUser, candidate);
        tokens.consume(raw, candidate, VERIFY_EMAIL, (user, instant) ->
            jdbc.update("UPDATE app_users SET email_verified_at = COALESCE(email_verified_at, ?) WHERE id = ?", instant, user));
    }

    void reset(String raw, String password, UUID signedInUser) {
        countCompletion();
        UUID candidate = tokens.candidate(raw, RESET_PASSWORD);
        requireMatchingUser(signedInUser, candidate);
        String hash = accounts.hashPassword(password);
        tokens.consume(raw, candidate, RESET_PASSWORD, (user, instant) -> {
            jdbc.update("UPDATE app_users SET password_hash = ?, session_version = session_version + 1 WHERE id = ?", hash, user);
            tokens.invalidateOutstanding(user, instant);
        });
    }

    private static void requireMatchingUser(UUID signedIn, UUID recipient) {
        if (signedIn != null && !signedIn.equals(recipient)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                "Sign out of the current account before using this email link.");
        }
    }

    private void dispatch(String email, AccountEmailTokens.Purpose purpose) {
        if (!settings.deliveryEnabled()) {
            return;
        }
        String mailbox = AccountService.normalizeEmail(email);
        if (allowDispatch(new DispatchKey(mailbox, purpose))) {
            try {
                sender.execute(() -> deliver(mailbox, purpose));
            } catch (RejectedExecutionException saturated) {
                LOG.warn("Account email queue is unavailable.");
            }
        }
    }

    private void deliver(String email, AccountEmailTokens.Purpose purpose) {
        try {
            var issued = tokens.issue(email, purpose);
            if (issued == null) {
                return;
            }
            try {
                mail.send(issued, purpose);
            } catch (MessagingException unavailable) {
                LOG.warn("Account email delivery did not complete.");
                tokens.deliveryFailed(issued.digest());
            }
        } catch (RuntimeException unavailable) {
            LOG.warn("Account email processing did not complete.");
        }
    }

    private synchronized boolean allowDispatch(DispatchKey key) {
        rollWindow();
        int count = dispatches.getOrDefault(key, 0);
        if (count >= 4 || dispatched >= 80) {
            return false;
        }
        dispatches.put(key, count + 1);
        dispatched++;
        return true;
    }

    private synchronized void countCompletion() {
        rollWindow();
        if (completions >= 120) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Try the account link again in a minute.");
        }
        completions++;
    }

    private void rollWindow() {
        Instant now = clock.instant();
        if (!now.isBefore(windowStart.plusSeconds(60))) {
            windowStart = now;
            dispatches.clear();
            dispatched = 0;
            completions = 0;
        }
    }

    @PreDestroy
    void stop() {
        sender.shutdownNow();
    }

    private record DispatchKey(String mailbox, AccountEmailTokens.Purpose purpose) {}
}
