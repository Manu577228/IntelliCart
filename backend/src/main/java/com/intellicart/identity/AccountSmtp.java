package com.intellicart.identity;

import jakarta.mail.Authenticator;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("postgres")
class AccountSmtp {
    private final AccountEmailSettings settings;
    private final Session mail;

    AccountSmtp(AccountEmailSettings settings) {
        this.settings = settings;
        this.mail = settings.deliveryEnabled() ? configure(settings) : null;
    }

    void send(AccountEmailTokens.Issued issued, AccountEmailTokens.Purpose purpose) throws MessagingException {
        var origin = settings.origin();
        String link = origin.resolve(purpose.path + "#token=" + issued.raw()).toASCIIString();
        String body = switch (purpose) {
            case VERIFY_EMAIL -> "Confirm your email address with the link below. This single-use link expires in 24 hours.";
            case RESET_PASSWORD -> "Choose a new password with the link below. This single-use link expires in 30 minutes.";
        };
        var message = new MimeMessage(mail);
        message.setFrom(new InternetAddress(settings.sender()));
        message.setRecipient(Message.RecipientType.TO, new InternetAddress(issued.email()));
        message.setSubject(purpose.subject, StandardCharsets.UTF_8.name());
        message.setText(body + "\n\n" + link + "\n\nIf you did not request this email, you can ignore it.\n",
            StandardCharsets.UTF_8.name());
        Transport.send(message);
    }

    private static Session configure(AccountEmailSettings settings) {
        boolean authenticated = !settings.username().isBlank();
        var properties = new Properties();
        properties.setProperty("mail.smtp.host", settings.host());
        properties.setProperty("mail.smtp.port", Integer.toString(settings.port()));
        properties.setProperty("mail.smtp.auth", Boolean.toString(authenticated));
        properties.setProperty("mail.smtp.starttls.enable", Boolean.toString(settings.startTls()));
        properties.setProperty("mail.smtp.starttls.required", Boolean.toString(settings.startTls()));
        properties.setProperty("mail.smtp.ssl.checkserveridentity", "true");
        properties.setProperty("mail.smtp.connectiontimeout", "3000");
        properties.setProperty("mail.smtp.timeout", "3000");
        properties.setProperty("mail.smtp.writetimeout", "3000");
        Authenticator authenticator = authenticated ? new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(settings.username(), settings.password());
            }
        } : null;
        return Session.getInstance(properties, authenticator);
    }
}
