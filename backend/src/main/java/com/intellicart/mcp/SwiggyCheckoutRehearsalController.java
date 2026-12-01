package com.intellicart.mcp;

import static com.intellicart.mcp.CheckoutRehearsalModels.*;

import com.intellicart.household.HouseholdAccess;
import com.intellicart.household.HouseholdAccess.Membership;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/integrations/swiggy/checkout")
final class SwiggyCheckoutRehearsalController {
    private static final String REQUEST_HOUSEHOLD = "X-IntelliCart-Household";
    private final CheckoutRehearsalService service;
    private final HouseholdAccess accounts;

    SwiggyCheckoutRehearsalController(ObjectProvider<CheckoutRehearsalService> service, ObjectProvider<HouseholdAccess> accounts) {
        this.service = service.getIfAvailable();
        this.accounts = accounts.getIfAvailable();
    }

    @ModelAttribute
    void responseHeaders(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store, private");
    }

    @GetMapping("/status")
    Status status(HttpServletRequest request, @RequestHeader(name = REQUEST_HOUSEHOLD, required = false) UUID expected) {
        if (service == null || request.getSession(false) == null || expected == null) return new Status(false, "rehearsal", false);
        try {
            membership(request, expected);
            return new Status(true, "rehearsal", false);
        } catch (ResponseStatusException unavailable) {
            return new Status(false, "rehearsal", false);
        }
    }

    @PostMapping("/quote")
    Quote quote(HttpServletRequest request, @RequestHeader(REQUEST_HOUSEHOLD) UUID expected, @Valid @RequestBody QuoteRequest input) {
        var actor = membership(request, expected);
        return service.quote(actor, Provider.parse(input.server()), input.scenario());
    }

    @PostMapping("/confirm")
    Attempt confirm(HttpServletRequest request, @RequestHeader(REQUEST_HOUSEHOLD) UUID expected, @Valid @RequestBody ConfirmRequest input) {
        var actor = membership(request, expected);
        return service.confirm(actor, input);
    }

    @GetMapping("/attempts/{id}")
    Attempt attempt(HttpServletRequest request, @RequestHeader(REQUEST_HOUSEHOLD) UUID expected, @PathVariable UUID id) {
        var actor = membership(request, expected);
        return service.status(actor, id);
    }

    @PostMapping("/reconcile")
    Attempt reconcile(HttpServletRequest request, @RequestHeader(REQUEST_HOUSEHOLD) UUID expected, @Valid @RequestBody ReconcileRequest input) {
        var actor = membership(request, expected);
        return service.reconcile(actor, input.quoteId());
    }

    @ExceptionHandler(SwiggyFailure.class)
    ProblemDetail providerFailure(SwiggyFailure rejected) {
        return ProblemDetail.forStatusAndDetail(rejected.status, rejected.getMessage());
    }

    private Membership membership(HttpServletRequest request, UUID expected) {
        if (accounts == null || service == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Checkout rehearsal requires the PostgreSQL profile.");
        }
        Membership active = accounts.requireActive(request.getSession(false));
        if (!active.householdId().equals(expected)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The active household changed. Refresh the rehearsal.");
        }
        return active;
    }
}
