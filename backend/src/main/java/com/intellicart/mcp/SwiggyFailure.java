package com.intellicart.mcp;

import java.time.Duration;
import org.springframework.http.HttpStatus;

final class SwiggyFailure extends RuntimeException {
    final HttpStatus status;
    final String code;
    final long retryAfter;

    SwiggyFailure(HttpStatus status, String code, String message) {
        this(status, code, message, 0);
    }

    private SwiggyFailure(HttpStatus status, String code, String message, long retryAfter) {
        super(message);
        this.status = status;
        this.code = code;
        this.retryAfter = retryAfter;
    }

    static SwiggyFailure auth() {
        return new SwiggyFailure(HttpStatus.UNAUTHORIZED, "swiggy_reconnect", "Connect your Swiggy account to continue.");
    }

    static SwiggyFailure revoked() {
        return new SwiggyFailure(HttpStatus.UNAUTHORIZED, "swiggy_revoked", "The Swiggy session ended. Connect it again to continue.");
    }

    static SwiggyFailure invalid(String message) {
        return new SwiggyFailure(HttpStatus.BAD_REQUEST, "invalid_swiggy_request", message);
    }

    static SwiggyFailure unavailable() {
        return new SwiggyFailure(HttpStatus.SERVICE_UNAVAILABLE, "swiggy_unavailable", "Swiggy is temporarily unavailable.");
    }

    static SwiggyFailure malformed() {
        return new SwiggyFailure(HttpStatus.BAD_GATEWAY, "swiggy_invalid_response", "Swiggy returned an unexpected response.");
    }

    static SwiggyFailure forbidden() {
        return new SwiggyFailure(HttpStatus.FORBIDDEN, "swiggy_forbidden", "Swiggy did not grant access to this action.");
    }

    static SwiggyFailure unavailableTool() {
        return new SwiggyFailure(HttpStatus.FAILED_DEPENDENCY, "swiggy_tool_unavailable", "This read-only tool is missing or has changed.");
    }

    static SwiggyFailure rejected() {
        return new SwiggyFailure(HttpStatus.UNPROCESSABLE_ENTITY, "swiggy_tool_rejected", "Swiggy could not complete this request.");
    }

    static SwiggyFailure throttled(Duration duration) {
        return new SwiggyFailure(HttpStatus.TOO_MANY_REQUESTS, "swiggy_rate_limit", "Swiggy is rate limiting requests. Try again shortly.",
                Math.max(1, duration.toSeconds() + (duration.toNanosPart() == 0 ? 0 : 1)));
    }
}
