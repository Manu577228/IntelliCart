package com.intellicart.identity;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import java.net.URI;
import java.util.Locale;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("postgres")
class AccountEmailSettings {
    private static final Set<String> LOOPBACK = Set.of("localhost", "127.0.0.1", "[::1]");
    private static final Set<String> DEVELOPMENT_SMTP = Set.of("localhost", "127.0.0.1", "[::1]", "mailpit");

    private final boolean deliveryEnabled;
    private final boolean verificationRequired;
    private final URI origin;
    private final String smtpHost;
    private final int smtpPort;
    private final String sender;
    private final boolean startTls;
    private final String username;
    private final String password;
    @Value("${INTELLICART_EMAIL_PROVIDER:smtp}") private String provider = "smtp";
    @Value("${RESEND_API_KEY:}") private String resendKey = "";


    AccountEmailSettings(
        @Value("${INTELLICART_EMAIL_ENABLED:false}") boolean deliveryEnabled,
        @Value("${INTELLICART_REQUIRE_VERIFIED_EMAIL:false}") boolean verificationRequired,
        @Value("${INTELLICART_EMAIL_PUBLIC_ORIGIN:http://localhost:5173}") String origin,
        @Value("${INTELLICART_SMTP_HOST:mailpit}") String smtpHost,
        @Value("${INTELLICART_SMTP_PORT:1025}") int smtpPort,
        @Value("${INTELLICART_SMTP_FROM:no-reply@intellicart.test}") String sender,
        @Value("${INTELLICART_SMTP_STARTTLS:false}") boolean startTls,
        @Value("${INTELLICART_SMTP_USERNAME:}") String username,
        @Value("${INTELLICART_SMTP_PASSWORD:}") String password
    ) {
        if (verificationRequired && !deliveryEnabled) {
            throw new IllegalStateException("Requiring verified email needs account email delivery enabled.");
        }
        this.deliveryEnabled = deliveryEnabled;
        this.verificationRequired = verificationRequired;
        this.origin = deliveryEnabled ? readOrigin(origin) : null;
        this.smtpHost = smtpHost;
        this.smtpPort = smtpPort;
        this.sender = sender;
        this.startTls = startTls;
        this.username = username;
        this.password = password;
        if (deliveryEnabled) {
            validateSmtp();
        }
    }

    @jakarta.annotation.PostConstruct
    void validateProvider() {
        if (!deliveryEnabled) return;
        if ("resend".equals(provider)) {
            if (resendKey.isBlank() || !"https".equalsIgnoreCase(origin.getScheme())) {
                throw new IllegalStateException("Resend requires an API key and HTTPS account origin.");
            }
        } else if (!"smtp".equals(provider)) {
            throw new IllegalStateException("Unknown account email provider.");
        }
    }

    boolean resend() { return "resend".equals(provider); }
    String resendKey() { return resendKey; }

    private static URI readOrigin(String raw) {
        try {
            URI origin = URI.create(raw);
            String host = origin.getHost();
            if (host != null && origin.getUserInfo() == null && origin.getQuery() == null && origin.getFragment() == null
                && (origin.getPath().isEmpty() || origin.getPath().equals("/"))
                && ("https".equalsIgnoreCase(origin.getScheme()) || "http".equalsIgnoreCase(origin.getScheme())
                    && LOOPBACK.contains(host.toLowerCase(Locale.ROOT)))) {
                return origin;
            }
        } catch (IllegalArgumentException invalid) {
            // Avoid echoing server configuration into logs.
        }
        throw new IllegalStateException("Account email links need an HTTP loopback or HTTPS origin.");
    }

    private void validateSmtp() {
        if (smtpHost.isBlank() || smtpPort < 1 || smtpPort > 65_535) {
            throw new IllegalStateException("Account email needs a valid SMTP host and port.");
        }
        if (!startTls && (!DEVELOPMENT_SMTP.contains(smtpHost.toLowerCase(Locale.ROOT)) || !username.isBlank())) {
            throw new IllegalStateException("Remote or authenticated account SMTP needs required STARTTLS.");
        }
        if (username.isBlank() != password.isBlank()) {
            throw new IllegalStateException("Account SMTP credentials need both a username and password.");
        }
        try {
            InternetAddress address = new InternetAddress(sender, true);
            address.validate();
            if (!sender.equals(address.getAddress())) {
                throw new AddressException("Expected a bare sender mailbox.");
            }
        } catch (AddressException invalid) {
            throw new IllegalStateException("Account email needs a valid sender mailbox.");
        }
    }

    boolean deliveryEnabled() { return deliveryEnabled; }

    boolean verificationRequired() { return verificationRequired; }

    URI origin() { return origin; }

    String host() { return smtpHost; }

    int port() { return smtpPort; }

    String sender() { return sender; }

    boolean startTls() { return startTls; }

    String username() { return username; }

    String password() { return password; }
}
