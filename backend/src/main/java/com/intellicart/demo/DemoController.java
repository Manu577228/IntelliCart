package com.intellicart.demo;

import static com.intellicart.demo.DemoModels.*;

import com.intellicart.algorithms.ExpenseSettlement;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.MediaType;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/demo")
class DemoController {
    private static final String SESSION_ATTRIBUTE = DemoSession.class.getName();
    private final Clock clock;
    private final boolean secureCookies;

    DemoController(Clock clock, @Value("${SESSION_SECURE:false}") boolean secureCookies) {
        this.clock = clock;
        this.secureCookies = secureCookies;
    }

    @ModelAttribute
    void responseHeaders(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader("X-IntelliCart-Mode", "synthetic-demo");
        if ("GET".equals(request.getMethod()) && request.getAttribute(CsrfToken.class.getName()) instanceof CsrfToken token) {
            response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from("XSRF-TOKEN", token.getToken())
                .sameSite("Strict").secure(secureCookies).path("/").build().toString());
        }
    }

    @GetMapping("/dashboard")
    Dashboard dashboard(HttpSession session) {
        return state(session).dashboard();
    }

    @GetMapping("/pantry")
    List<Pantry> pantry(HttpSession session) {
        return state(session).pantry();
    }

    @PostMapping("/pantry")
    List<Pantry> add(HttpSession session, @Valid @RequestBody PantryRequest request) {
        return mutate(session).add(request);
    }

    @PostMapping("/pantry/{id}/adjust")
    List<Pantry> adjust(HttpSession session, @PathVariable String id, @Valid @RequestBody StockAdjustment request) {
        return mutate(session).adjust(id, request.delta());
    }

    @GetMapping("/plan")
    Plan currentPlan(HttpSession session) {
        return state(session).currentPlan();
    }

    @PostMapping("/plan")
    Plan plan(HttpSession session, @Valid @RequestBody PlanRequest request) {
        return mutate(session).plan(request);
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
    Optimization optimize(HttpSession session, @Valid @RequestBody OptimizeRequest request) {
        return mutate(session).optimize(request);
    }

    @GetMapping("/cart")
    Cart cart(HttpSession session) {
        return state(session).cart();
    }

    @PostMapping("/cart/review")
    Cart review(HttpSession session, @Valid @RequestBody OptimizeRequest request) {
        return mutate(session).review(request);
    }

    @PostMapping("/cart/approve")
    Cart approve(HttpSession session, @Valid @RequestBody ApprovalRequest request) {
        return mutate(session).approve(request);
    }

    @PostMapping("/cart/simulate")
    Cart simulate(HttpSession session, @Valid @RequestBody SimulateRequest request) {
        return mutate(session).simulate(request);
    }

    @PostMapping("/cart/cancel")
    Cart cancel(HttpSession session) {
        return mutate(session).cancel();
    }

    @GetMapping("/analytics")
    Analytics analytics(HttpSession session) {
        return state(session).analytics();
    }

    @GetMapping("/notifications")
    List<Notification> notifications(HttpSession session) {
        return state(session).notifications();
    }

    @GetMapping("/forecast")
    List<Forecast> forecast(HttpSession session) {
        return state(session).forecast();
    }

    @PostMapping("/assistant")
    AssistantReply assistant(HttpSession session, @Valid @RequestBody AssistantRequest request) {
        return DemoAssistant.answer(request.message(), mutate(session));
    }

    @PostMapping(value = "/assistant/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter streamAssistant(HttpSession session, @Valid @RequestBody AssistantRequest request) throws IOException {
        AssistantReply reply = DemoAssistant.answer(request.message(), mutate(session));
        var stream = new SseEmitter(5000L);
        stream.send(SseEmitter.event().name("reply").data(reply, MediaType.APPLICATION_JSON));
        stream.complete();
        return stream;
    }

    @PostMapping("/groups/split")
    Split split(HttpSession session, @Valid @RequestBody SplitRequest request) {
        mutate(session);
        return ExpenseSettlement.calculate(request.totalPaise(), request.members());
    }

    @GetMapping("/session/export")
    Map<String, Object> export(HttpSession session) {
        return state(session).export();
    }

    @PostMapping("/reset")
    Dashboard reset(HttpSession session) {
        return mutate(session).reset();
    }

    private DemoSession mutate(HttpSession session) {
        DemoSession current = state(session);
        current.countWrite();
        return current;
    }

    private DemoSession state(HttpSession session) {
        synchronized (session) {
            if (session.getAttribute(SESSION_ATTRIBUTE) instanceof DemoSession existing) {
                return existing;
            }
            var created = new DemoSession(clock);
            session.setAttribute(SESSION_ATTRIBUTE, created);
            return created;
        }
    }
}
