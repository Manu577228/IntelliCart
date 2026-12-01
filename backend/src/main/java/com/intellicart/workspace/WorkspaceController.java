package com.intellicart.workspace;

import static com.intellicart.demo.DemoModels.*;

import com.intellicart.algorithms.ExpenseSettlement;
import com.intellicart.demo.DemoFixtures;
import com.intellicart.household.HouseholdAccess;
import com.intellicart.household.HouseholdAccess.Membership;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/household")
@Profile("postgres")
class WorkspaceController {
    private static final String CONTEXT = WorkspaceController.class.getName() + ".context";
    private static final String RATE = WorkspaceController.class.getName() + ".rate";
    private final HouseholdAccess access;
    private final WorkspaceService workspace;
    private final WorkspaceAssistant assistant;
    private final Clock clock;

    WorkspaceController(HouseholdAccess access, WorkspaceService workspace, WorkspaceAssistant assistant, Clock clock) {
        this.access = access;
        this.workspace = workspace;
        this.assistant = assistant;
        this.clock = clock;
    }

    @ModelAttribute
    void authorize(@RequestHeader(name = "X-IntelliCart-Household", required = false) UUID expected,
            HttpServletRequest request, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store, private");
        response.setHeader("X-IntelliCart-Mode", "private-household");
        HttpSession session = request.getSession(false);
        if (session == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sign in to access your household.");
        var active = access.requireActive(session);
        if (!active.householdId().equals(expected)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The active household changed. Refresh the workspace before trying again.");
        }
        if ("POST".equals(request.getMethod()) && !quota(session).count(clock.instant(), false)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "The workspace write limit was reached. Try again in a minute.");
        }
        request.setAttribute(CONTEXT, active);
    }

    @GetMapping("/dashboard")
    Dashboard dashboard(HttpServletRequest request) {
        return workspace.dashboard(member(request));
    }

    @GetMapping("/pantry")
    List<Pantry> pantry(HttpServletRequest request) {
        return workspace.pantry(member(request));
    }

    @PostMapping("/pantry")
    List<Pantry> addPantry(HttpServletRequest request, @Valid @RequestBody PantryRequest input) {
        return workspace.addPantry(member(request), input);
    }

    @PostMapping("/pantry/{id}/adjust")
    List<Pantry> adjustPantry(HttpServletRequest request, @PathVariable UUID id, @Valid @RequestBody StockAdjustment input) {
        return workspace.adjustPantry(member(request), id, input);
    }

    @GetMapping("/plan")
    org.springframework.http.ResponseEntity<Plan> plan(HttpServletRequest request) {
        Plan plan = workspace.plan(member(request));
        return plan == null ? org.springframework.http.ResponseEntity.noContent().build() : org.springframework.http.ResponseEntity.ok(plan);
    }

    @PostMapping("/plan")
    Plan generatePlan(HttpServletRequest request, @Valid @RequestBody PlanRequest input) {
        return workspace.generatePlan(member(request), input);
    }

    @GetMapping("/catalog")
    List<Pack> catalog() {
        return DemoFixtures.CATALOG;
    }

    @GetMapping("/restaurants")
    List<Restaurant> restaurants() {
        return DemoFixtures.RESTAURANTS;
    }

    @PostMapping("/optimize")
    Optimization optimize(HttpServletRequest request, @Valid @RequestBody OptimizeRequest input) {
        return workspace.optimize(member(request), input);
    }

    @GetMapping("/cart")
    Cart cart(HttpServletRequest request) {
        return workspace.cart(member(request));
    }

    @PostMapping("/cart/review")
    Cart review(HttpServletRequest request, @Valid @RequestBody OptimizeRequest input) {
        return workspace.review(member(request), input);
    }

    @PostMapping("/cart/approve")
    Cart approve(HttpServletRequest request, @Valid @RequestBody ApprovalRequest input) {
        return workspace.approve(member(request), input);
    }

    @PostMapping("/cart/simulate")
    Cart simulate(HttpServletRequest request, @Valid @RequestBody SimulateRequest input) {
        return workspace.simulate(member(request), input);
    }

    @PostMapping("/cart/cancel")
    Cart cancel(HttpServletRequest request) {
        return workspace.cancel(member(request));
    }

    @GetMapping("/analytics")
    Analytics analytics(HttpServletRequest request) {
        return workspace.analytics(member(request));
    }

    @GetMapping("/spending")
    List<WorkspaceModels.SpendingRecord> spending(HttpServletRequest request) {
        return workspace.spending(member(request));
    }

    @PostMapping("/spending")
    List<WorkspaceModels.SpendingRecord> addSpending(HttpServletRequest request, @Valid @RequestBody WorkspaceModels.SpendingRequest input) {
        return workspace.addSpending(member(request), input);
    }

    @GetMapping("/notifications")
    List<Notification> notifications(HttpServletRequest request) {
        return workspace.notifications(member(request));
    }

    @GetMapping("/forecast")
    List<Forecast> forecast(HttpServletRequest request) {
        return workspace.forecast(member(request));
    }

    @PostMapping("/groups/split")
    Split split(@Valid @RequestBody SplitRequest input) {
        return ExpenseSettlement.calculate(input.totalPaise(), input.members());
    }

    @GetMapping("/assistant/status")
    WorkspaceModels.AssistantStatus assistantStatus() {
        return new WorkspaceModels.AssistantStatus(assistant.modelAvailable(), assistant.provider());
    }

    @PostMapping("/assistant")
    WorkspaceModels.AssistantReply respond(HttpServletRequest request, @Valid @RequestBody WorkspaceModels.AssistantRequest input) {
        return assistant.respond(member(request), input, modelQuota(request, input));
    }

    @PostMapping(value = "/assistant/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter stream(HttpServletRequest request, @Valid @RequestBody WorkspaceModels.AssistantRequest input) {
        Membership member = member(request);
        boolean modelAllowed = modelQuota(request, input);
        var stream = new SseEmitter(50_000L);
        Thread.startVirtualThread(() -> {
            try {
                stream.send(SseEmitter.event().name("status").data(Map.of("phase", "interpreting")));
                var reply = assistant.respond(member, input, modelAllowed);
                stream.send(SseEmitter.event().name("reply").data(reply, MediaType.APPLICATION_JSON));
                stream.complete();
            } catch (IOException | RuntimeException failure) {
                stream.completeWithError(failure);
            }
        });
        return stream;
    }

    @GetMapping("/assistant/history")
    List<WorkspaceModels.AssistantHistory> assistantHistory(HttpServletRequest request) {
        return assistant.history(member(request));
    }

    @PostMapping("/assistant/history/clear")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void clearAssistantHistory(HttpServletRequest request) {
        assistant.clear(member(request));
    }

    @GetMapping("/session/export")
    Map<String, Object> export(HttpServletRequest request) {
        return workspace.export(member(request));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail invalidInput(IllegalArgumentException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    @ExceptionHandler(IllegalStateException.class)
    ProblemDetail conflict(IllegalStateException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
    }

    private static Membership member(HttpServletRequest request) {
        return (Membership) request.getAttribute(CONTEXT);
    }

    private boolean modelQuota(HttpServletRequest request, WorkspaceModels.AssistantRequest input) {
        return input.useModel() && assistant.modelAvailable() && quota(request.getSession(false)).count(clock.instant(), true);
    }

    private static Quota quota(HttpSession session) {
        synchronized (session) {
            if (session.getAttribute(RATE) instanceof Quota quota) return quota;
            var created = new Quota();
            session.setAttribute(RATE, created);
            return created;
        }
    }

    private static final class Quota {
        private Instant started;
        private int writes;
        private int modelRequests;

        synchronized boolean count(Instant now, boolean model) {
            if (started == null || !now.isBefore(started.plusSeconds(60))) {
                started = now;
                writes = 0;
                modelRequests = 0;
            }
            return model ? modelRequests++ < 5 : writes++ < 60;
        }
    }
}
