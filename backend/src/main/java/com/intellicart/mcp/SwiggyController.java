package com.intellicart.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.intellicart.identity.AccountSessionGuard;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.WebUtils;

@RestController
@RequestMapping("/api/integrations/swiggy")
final class SwiggyController {
    private static final Logger LOG = LoggerFactory.getLogger(SwiggyController.class);
    private static final String SESSION_KEY = SwiggyController.class.getName() + ".connection";
    private static final URI DEFAULT_ORIGIN = URI.create("http://localhost:5173");
    private static final String CALLBACK_PATH = "/api/integrations/swiggy/callback";
    private static final String DEMO_RETURN = "/app/integration";
    private static final String HOUSEHOLD_RETURN = "/home/integration";
    private static final String MODE = "authenticated-read-only";
    private static final Set<String> LOOPBACK_ADDRESSES = Set.of("127.0.0.1", "::1", "0:0:0:0:0:0:0:1");
    private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1");

    private final boolean enabled;
    private final URI localOrigin;
    private final boolean hosted;
    private final AccountSessionGuard accountGuard;
    private final SwiggyOAuth oauth;
    private final SwiggyGateway gateway;
    private final SwiggyDiscovery discovery;

    @Autowired
    SwiggyController(ObjectMapper mapper, @Value("${intellicart.mcp.enabled:false}") boolean enabled,
            @Value("${INTELLICART_MCP_LOCAL_ORIGIN:${intellicart.mcp.local-origin:http://localhost:5173}}") String origin,
            ObjectProvider<AccountSessionGuard> accountGuard) {
        this(mapper, enabled, origin, accountGuard.getIfAvailable());
    }

    SwiggyController(ObjectMapper mapper, boolean enabled, String origin) {
        this(mapper, enabled, origin, (AccountSessionGuard) null);
    }

    private SwiggyController(ObjectMapper mapper, boolean enabled, String origin, AccountSessionGuard accountGuard) {
        this.enabled = enabled;
        this.accountGuard = accountGuard;
        this.localOrigin = enabled ? configuredOrigin(origin) : DEFAULT_ORIGIN;
        this.hosted = "https".equals(localOrigin.getScheme());
        if (enabled && hosted && accountGuard == null) {
            throw new IllegalStateException("Hosted Swiggy requires persistent verified accounts");
        }
        SwiggyHttp http = new SwiggyHttp(mapper);
        this.oauth = new SwiggyOAuth(http, localOrigin.resolve(CALLBACK_PATH));
        this.gateway = new SwiggyGateway(http, oauth);
        this.discovery = new SwiggyDiscovery(gateway);
    }

    public record Status(boolean enabled, boolean connected, String mode) {}
    public record ConnectionLink(URI authorizationUrl) {}
    public record ConnectRequest(String returnTo) {}
    public record ServerRequest(String server) {}
    public record AddressRequest(String server, Integer page) {}
    public record SearchRequest(String server, String query, String addressId) {}
    public record CartRequest(String server, String addressId) {}
    public record DineoutSearch(String query, Double latitude, Double longitude) {}
    public record RestaurantRequest(String restaurantId) {}
    public record SlotRequest(String restaurantId, String date) {}
    public record EventDiscovery(Double latitude, Double longitude) {}
    public record EventRequest(String eventId) {}
    public record CollectionRequest(String collectionId) {}

    @ModelAttribute
    void setHeaders(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store, private");
        response.setHeader("Referrer-Policy", "no-referrer");
    }

    @GetMapping("/status")
    Status status(HttpServletRequest request) {
        boolean available = available(request);
        SwiggyGateway.Connection connection = available ? currentConnection(request) : null;
        if (connection == null) return new Status(available, false, MODE);
        synchronized (connection) {
            boolean connected = connection.tokens != null && (connection.tokens.expiresAt().isAfter(Instant.now())
                    || connection.tokens.refresh() != null);
            return new Status(true, connected, MODE);
        }
    }

    @PostMapping("/connect")
    ConnectionLink connect(HttpServletRequest request, @RequestBody(required = false) ConnectRequest input) {
        requirePostAccess(request);
        String destination = input == null || input.returnTo() == null ? "demo" : input.returnTo();
        String returnPath = switch (destination) {
            case "demo" -> DEMO_RETURN;
            case "household" -> HOUSEHOLD_RETURN;
            default -> throw SwiggyFailure.invalid("Select an IntelliCart workspace for this connection.");
        };
        HttpSession session = request.getSession(true);
        SwiggyGateway.Connection connection;
        synchronized (WebUtils.getSessionMutex(session)) {
            connection = currentConnection(request);
            if (connection == null) {
                connection = new SwiggyGateway.Connection();
                session.setAttribute(SESSION_KEY, connection);
            }
        }
        synchronized (connection) {
            connection.checkBackoff();
            if (connection.tokens != null) {
                throw new SwiggyFailure(HttpStatus.CONFLICT, "swiggy_already_connected", "This session is already connected.");
            }
            try {
                connection.pending = oauth.start();
                connection.returnPath = returnPath;
                return new ConnectionLink(connection.pending.authorizationUrl());
            } catch (SwiggyFailure failure) {
                connection.recordBackoff(failure);
                throw failure;
            }
        }
    }

    @GetMapping("/callback")
    ResponseEntity<Void> callback(HttpServletRequest request, @RequestParam(required = false) String code,
            @RequestParam(required = false) String state, @RequestParam(required = false) String error) {
        requireAvailable(request);
        SwiggyGateway.Connection connection = currentConnection(request);
        if (connection == null) return redirect(DEMO_RETURN, "error");
        synchronized (connection) {
            SwiggyOAuth.Pending pending = connection.pending;
            if (!SwiggyOAuth.matches(pending, state)) return redirect(DEMO_RETURN, "error");
            String returnPath = HOUSEHOLD_RETURN.equals(connection.returnPath) ? HOUSEHOLD_RETURN : DEMO_RETURN;
            connection.pending = null;
            connection.returnPath = null;
            if (error != null) return redirect(returnPath, "denied");
            if (code == null || code.isBlank() || code.length() > 4_096) return redirect(returnPath, "error");
            try {
                connection.checkBackoff();
                SwiggyOAuth.Tokens tokens = oauth.exchange(pending, code);
                request.changeSessionId();
                connection.tokens = tokens;
                return redirect(returnPath, "connected");
            } catch (SwiggyFailure failure) {
                connection.recordBackoff(failure);
                LOG.info("Swiggy connection callback outcome={}", failure.code);
                return redirect(returnPath, "error");
            }
        }
    }

    @PostMapping("/disconnect")
    ResponseEntity<Void> disconnect(HttpServletRequest request) {
        requirePostAccess(request);
        SwiggyGateway.Connection connection = currentConnection(request);
        if (connection != null) {
            synchronized (connection) {
                SwiggyOAuth.Tokens tokens = connection.tokens;
                connection.clear();
                if (tokens != null) {
                    connection.checkBackoff();
                    try {
                        oauth.revoke(tokens);
                    } catch (SwiggyFailure failure) {
                        connection.recordBackoff(failure);
                        if (failure.status != HttpStatus.UNAUTHORIZED) throw failure;
                    }
                }
            }
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/capabilities")
    SwiggyGateway.Capabilities capabilities(HttpServletRequest request, @RequestBody ServerRequest input) {
        return gateway.capabilities(requireConnection(request), SwiggyGateway.Server.parse(input.server()));
    }

    @PostMapping("/addresses")
    SwiggyGateway.AddressPage addresses(HttpServletRequest request, @RequestBody AddressRequest input) {
        SwiggyGateway.Connection connection = requireConnection(request);
        int page = input.page() == null ? 1 : input.page();
        if (page < 1 || page > 50) throw SwiggyFailure.invalid("Select a saved address page from 1 to 50.");
        return gateway.addresses(connection, SwiggyGateway.Server.delivery(input.server()), page);
    }

    @PostMapping("/search")
    SwiggyGateway.SearchPage search(HttpServletRequest request, @RequestBody SearchRequest input) {
        SwiggyGateway.Connection connection = requireConnection(request);
        String query = validatedQuery(input.query());
        String addressId = validatedAddress(input.addressId());
        return gateway.search(connection, SwiggyGateway.Server.delivery(input.server()), query, addressId);
    }

    @PostMapping("/cart")
    SwiggyCart.View cart(HttpServletRequest request, @RequestBody CartRequest input) {
        var connection = requireConnection(request);
        var server = SwiggyGateway.Server.delivery(input.server());
        String addressId = server == SwiggyGateway.Server.FOOD ? validatedAddress(input.addressId()) : null;
        return gateway.cart(connection, server, addressId);
    }

    @PostMapping("/dineout/search")
    SwiggyDiscovery.DineoutPage dineoutSearch(HttpServletRequest request, @RequestBody DineoutSearch input) {
        var connection = requireConnection(request);
        return discovery.restaurants(connection, validatedQuery(input.query()),
                SwiggyDiscovery.Coordinates.validate(input.latitude(), input.longitude()));
    }

    @PostMapping("/dineout/details")
    SwiggyDiscovery.DineoutDetails dineoutDetails(HttpServletRequest request, @RequestBody RestaurantRequest input) {
        return discovery.restaurant(requireConnection(request), selectionId(input.restaurantId()));
    }

    @PostMapping("/dineout/slots")
    SwiggyDiscovery.Slots dineoutSlots(HttpServletRequest request, @RequestBody SlotRequest input) {
        var connection = requireConnection(request);
        return discovery.slots(connection, selectionId(input.restaurantId()), validatedDate(input.date()));
    }

    @PostMapping("/scenes/discover")
    SwiggyDiscovery.EventsPage events(HttpServletRequest request, @RequestBody EventDiscovery input) {
        return discovery.events(requireConnection(request), SwiggyDiscovery.Coordinates.validate(input.latitude(), input.longitude()));
    }

    @PostMapping("/scenes/collection")
    SwiggyDiscovery.EventsPage collection(HttpServletRequest request, @RequestBody CollectionRequest input) {
        return discovery.collection(requireConnection(request), selectionId(input.collectionId()));
    }

    @PostMapping("/scenes/details")
    SwiggyDiscovery.EventDetails event(HttpServletRequest request, @RequestBody EventRequest input) {
        return discovery.event(requireConnection(request), selectionId(input.eventId()));
    }

    @PostMapping("/scenes/shows")
    SwiggyDiscovery.Shows shows(HttpServletRequest request, @RequestBody EventRequest input) {
        return discovery.shows(requireConnection(request), selectionId(input.eventId()));
    }

    @ExceptionHandler(SwiggyFailure.class)
    ResponseEntity<Map<String, String>> handleFailure(SwiggyFailure failure) {
        LOG.info("Swiggy adapter outcome={} status={}", failure.code, failure.status.value());
        ResponseEntity.BodyBuilder response = ResponseEntity.status(failure.status);
        if (failure.retryAfter > 0) response.header(HttpHeaders.RETRY_AFTER, Long.toString(failure.retryAfter));
        return response.body(Map.of("code", failure.code, "message", failure.getMessage()));
    }

    private SwiggyGateway.Connection requireConnection(HttpServletRequest request) {
        requirePostAccess(request);
        SwiggyGateway.Connection connection = currentConnection(request);
        if (connection == null) throw SwiggyFailure.auth();
        return connection;
    }

    private static SwiggyGateway.Connection currentConnection(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        return session == null ? null : (SwiggyGateway.Connection) session.getAttribute(SESSION_KEY);
    }

    private void requirePostAccess(HttpServletRequest request) {
        requireAvailable(request);
        if (!localOrigin.toString().equals(request.getHeader(HttpHeaders.ORIGIN))) {
            throw new SwiggyFailure(HttpStatus.FORBIDDEN, "swiggy_origin", "Open IntelliCart from its configured origin.");
        }
    }

    private void requireAvailable(HttpServletRequest request) {
        if (!available(request)) {
            throw new SwiggyFailure(HttpStatus.SERVICE_UNAVAILABLE, "swiggy_disabled", "Local Swiggy discovery is disabled.");
        }
    }

    private boolean available(HttpServletRequest request) {
        if (!enabled || (!hosted && (!LOOPBACK_ADDRESSES.contains(request.getRemoteAddr())
                || !LOOPBACK_HOSTS.contains(request.getServerName())))) {
            return false;
        }
        HttpSession session = request.getSession(false);
        if (hosted ? accountGuard.permitsHostedProvider(session)
                : accountGuard == null || accountGuard.permitsOptionalProvider(session)) {
            return true;
        }
        SwiggyGateway.Connection blocked = currentConnection(request);
        if (blocked != null) {
            synchronized (blocked) {
                blocked.clear();
                session.removeAttribute(SESSION_KEY);
            }
        }
        return false;
    }

    private static ResponseEntity<Void> redirect(String returnPath, String outcome) {
        return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(returnPath + "?swiggy=" + outcome)).build();
    }

    private static String validatedQuery(String value) {
        String query = value == null ? "" : value.strip();
        if (query.isBlank() || query.length() > 120 || query.chars().anyMatch(Character::isISOControl)) {
            throw SwiggyFailure.invalid("Enter a search term of up to 120 characters.");
        }
        return query;
    }

    private static String selectionId(String id) {
        if (id == null || !id.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")) {
            throw SwiggyFailure.invalid("Choose a result from your current discovery session.");
        }
        return id;
    }

    private static String validatedAddress(String addressId) {
        if (addressId == null || addressId.isBlank() || addressId.length() > 256
                || addressId.chars().anyMatch(Character::isISOControl)) {
            throw SwiggyFailure.invalid("Choose a saved delivery address.");
        }
        return addressId;
    }

    private static String validatedDate(String date) {
        if (date != null && date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
            try {
                return LocalDate.parse(date).toString();
            } catch (DateTimeParseException ignored) {
                // Report a consistent invalid-date response.
            }
        }
        throw SwiggyFailure.invalid("Choose a date in YYYY-MM-DD format.");
    }

    private static URI configuredOrigin(String value) {
        URI uri = URI.create(value);
        if ("https".equals(uri.getScheme()) && "intellicart-rho.vercel.app".equals(uri.getHost())
                && uri.getPort() == -1 && uri.getRawUserInfo() == null && uri.getRawQuery() == null
                && uri.getRawFragment() == null && uri.getPath().isEmpty()) {
            return uri;
        }
        return localOrigin(value);
    }

    private static URI localOrigin(String value) {
        URI uri = URI.create(value);
        if (!"http".equals(uri.getScheme()) || !"localhost".equals(uri.getHost()) || uri.getPort() < 1
                || uri.getPort() > 65_535 || uri.getRawAuthority().contains("@")
                || uri.getRawQuery() != null || uri.getRawFragment() != null || !uri.getPath().isEmpty()) {
            throw new IllegalArgumentException("intellicart.mcp.local-origin must be an exact http://localhost:<port> origin");
        }
        return uri;
    }
}
