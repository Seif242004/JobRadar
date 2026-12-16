package com.jobradar.application.infra.mail;

import com.jobradar.application.application.port.MailDeliveryException;
import com.jobradar.application.application.port.MailDeliveryException.Kind;
import com.jobradar.application.application.port.MailSender;
import com.jobradar.application.domain.OutgoingEmail;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.net.SocketTimeoutException;
import java.time.Clock;
import java.util.UUID;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;

/**
 * SMTP through Spring Mail. Meant for Mailpit in docker compose, so the whole approve-and-send flow can
 * be exercised end to end without a Google account; every user's mail goes out from one configured
 * address.
 */
public final class SmtpMailSender implements MailSender {

    private final JavaMailSender mail;
    private final String from;
    private final boolean configured;
    private final Clock clock;

    public SmtpMailSender(JavaMailSender mail, String from, boolean configured, Clock clock) {
        this.mail = mail;
        this.from = from;
        this.configured = configured;
        this.clock = clock;
    }

    @Override
    public String name() {
        return "smtp";
    }

    @Override
    public Readiness readiness(UUID userId) {
        return configured ? Readiness.READY : Readiness.NOT_CONFIGURED;
    }

    @Override
    public String send(UUID userId, OutgoingEmail email) {
        MimeMessage message = MimeMessages.build(email, from, clock.instant());
        String messageId = messageId(message);
        try {
            mail.send(message);
            return messageId;
        } catch (MailAuthenticationException e) {
            throw new MailDeliveryException(Kind.FAILED, "the SMTP server refused the credentials", e);
        } catch (MailException e) {
            // A read timeout may come after the server accepted the DATA: possibly delivered.
            throw new MailDeliveryException(timedOut(e) ? Kind.UNCERTAIN : Kind.FAILED,
                    "the SMTP server did not accept the message", e);
        }
    }

    private static String messageId(MimeMessage message) {
        try {
            return message.getMessageID();
        } catch (MessagingException e) {
            throw new MailDeliveryException(Kind.FAILED, "the message could not be prepared", e);
        }
    }

    private static boolean timedOut(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SocketTimeoutException) {
                return true;
            }
        }
        return false;
    }
}
