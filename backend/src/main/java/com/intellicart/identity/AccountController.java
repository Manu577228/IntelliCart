package com.intellicart.identity;

import static com.intellicart.identity.AccountModels.*;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/account")
class AccountController {
    private final AccountService accounts;
    private final AccountSessionGuard sessions;
    private final AccountEmailActions email;
    private final AuthThrottle throttle;
    private final HttpSessionCsrfTokenRepository tokens;
    private final boolean secureCookies;

    AccountController(ObjectProvider<AccountService> accounts, ObjectProvider<AccountSessionGuard> sessions,
                      ObjectProvider<AccountEmailActions> email, ObjectProvider<AuthThrottle> throttle,
                      HttpSessionCsrfTokenRepository tokens, @Value("${SESSION_SECURE:false}") boolean secureCookies) {
        this.accounts = accounts.getIfAvailable();
        this.sessions = sessions.getIfAvailable();
        this.email = email.getIfAvailable();
        this.throttle = throttle.getIfAvailable();
        this.tokens = tokens;
        this.secureCookies = secureCookies;
    }

    @ModelAttribute
    void responseHeaders(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store, private");
    }

    @GetMapping("/session")
    SessionView status(HttpServletRequest request, HttpServletResponse response) {
        if (request.getAttribute(CsrfToken.class.getName()) instanceof CsrfToken token) {
            writeCsrfCookie(response, token);
        }
        return view(request.getSession(false));
    }

    @PostMapping("/register")
    SessionView register(@Valid @RequestBody Registration form,
                         HttpServletRequest request, HttpServletResponse response) {
        requireEnabled();
        throttle.count(AccountService.normalizeEmail(form.email()));
        SignedAccount account = accounts.register(form);
        email.requestVerification(account.user().email());
        return signIn(account, request, response);
    }

    @PostMapping("/login")
    SessionView login(@Valid @RequestBody Login form, HttpServletRequest request, HttpServletResponse response) {
        requireEnabled();
        throttle.count(AccountService.normalizeEmail(form.email()));
        return signIn(accounts.authenticate(form), request, response);
    }

    @PostMapping("/email-verification/request")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Accepted requestVerification(HttpServletRequest request) {
        requireEnabled();
        User user = sessions.requireUser(request.getSession(false));
        email.requestVerification(user.email());
        return new Accepted(true);
    }

    @PostMapping("/email-verification/complete")
    SessionView verifyEmail(@Valid @RequestBody EmailToken form, HttpServletRequest request) {
        requireEnabled();
        email.verify(form.token(), signedInId(request));
        return view(request.getSession(false));
    }

    @PostMapping("/password-recovery/request")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Accepted requestPasswordRecovery(@Valid @RequestBody EmailActionRequest form) {
        if (email != null) {
            email.requestPasswordReset(form.email());
        }
        return new Accepted(true);
    }

    @PostMapping("/password-recovery/complete")
    SessionView resetPassword(@Valid @RequestBody ResetPassword form,
                              HttpServletRequest request, HttpServletResponse response) {
        requireEnabled();
        email.reset(form.token(), form.password(), signedInId(request));
        return view(replaceSession(request, response));
    }

    @GetMapping("/preferences")
    Preferences preferences(HttpServletRequest request) {
        User user = requireUser(request);
        return accounts.preferences(user.id());
    }

    @PostMapping("/preferences")
    Preferences savePreferences(HttpServletRequest request, @Valid @RequestBody Preferences body) {
        User user = requireUser(request);
        return accounts.savePreferences(user.id(), body);
    }

    @GetMapping("/export")
    PersonalExport export(HttpServletRequest request) {
        User user = requireUser(request);
        return accounts.export(user);
    }

    @PostMapping("/logout")
    SessionView logout(HttpServletRequest request, HttpServletResponse response) {
        return view(replaceSession(request, response));
    }

    private SessionView signIn(SignedAccount account, HttpServletRequest request, HttpServletResponse response) {
        HttpSession session = replaceSession(request, response);
        AccountSession.signIn(session, account);
        return view(session);
    }

    private SessionView view(HttpSession session) {
        return accounts == null ? SessionView.unsigned(false, false, false) : accounts.view(session);
    }

    private HttpSession replaceSession(HttpServletRequest request, HttpServletResponse response) {
        HttpSession previous = request.getSession(false);
        if (previous != null) {
            previous.invalidate();
        }
        HttpSession active = request.getSession(true);
        CsrfToken token = tokens.generateToken(request);
        tokens.saveToken(token, request, response);
        writeCsrfCookie(response, token);
        return active;
    }

    private void writeCsrfCookie(HttpServletResponse response, CsrfToken token) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from("XSRF-TOKEN", token.getToken())
            .sameSite("Strict").secure(secureCookies).path("/").build().toString());
    }

    private UUID signedInId(HttpServletRequest request) {
        User user = sessions.user(request.getSession(false));
        return user == null ? null : user.id();
    }

    private User requireUser(HttpServletRequest request) {
        requireEnabled();
        return sessions.requireWorkspaceUser(request.getSession(false));
    }

    private void requireEnabled() {
        if (accounts == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Accounts require IntelliCart’s PostgreSQL profile.");
        }
    }
}
