package com.intellicart.identity;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
@Profile("postgres")
final class AuthThrottle {
    private static final int MAX_LOGIN_ATTEMPTS = 12;
    private static final int MAX_ALL_ATTEMPTS = 120;

    private final Clock clock;
    private final Map<String, Integer> attempts = new HashMap<>();
    private Instant started = Instant.MIN;
    private int total;

    AuthThrottle(Clock clock) {
        this.clock = clock;
    }

    synchronized void count(String email) {
        Instant now = clock.instant();
        if (!now.isBefore(started.plusSeconds(60))) {
            attempts.clear();
            total = 0;
            started = now;
        }
        int forEmail = attempts.getOrDefault(email, 0);
        if (total >= MAX_ALL_ATTEMPTS || forEmail >= MAX_LOGIN_ATTEMPTS) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many account requests. Try again in a minute.");
        }
        total++;
        attempts.put(email, forEmail + 1);
    }
}
