package com.jobradar.notification.infra.channel.email;

import com.jobradar.notification.application.ChannelException;
import com.jobradar.notification.application.OutboundMessage;
import com.jobradar.notification.application.port.ChannelSender;
import com.jobradar.notification.domain.ChannelKind;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

/**
 * Plain-text email over SMTP (Spring Mail; Mailpit locally). Used for apply-now alerts and the digest,
 * the two kinds worth an inbox; see {@code NotificationKind}.
 */
public class EmailSender implements ChannelSender {

    static final String FOOTER = "You get this email because email notifications are on in your JobRadar settings.";

    private final JavaMailSender mail;
    private final String from;

    /** @param mail null when no SMTP host is configured; the channel is then off */
    public EmailSender(JavaMailSender mail, String from) {
        this.mail = mail;
        this.from = from;
    }

    @Override
    public ChannelKind kind() {
        return ChannelKind.EMAIL;
    }

    @Override
    public boolean configured() {
        return mail != null;
    }

    @Override
    public void send(OutboundMessage message, Destination destination) throws ChannelException {
        if (mail == null) {
            throw ChannelException.permanent("email is not configured");
        }
        SimpleMailMessage email = new SimpleMailMessage();
        email.setFrom(from);
        email.setTo(destination.target());
        email.setSubject(message.title());
        StringBuilder text = new StringBuilder();
        if (message.body() != null && !message.body().isBlank()) {
            text.append(message.body()).append("\n\n");
        }
        text.append("Open in JobRadar: ").append(message.url()).append("\n\n-- \n").append(FOOTER);
        email.setText(text.toString());
        try {
            mail.send(email);
        } catch (MailParseException | MailPreparationException e) {
            throw ChannelException.permanent("the email could not be built: " + e.getMessage());
        } catch (MailAuthenticationException e) {
            // A configuration problem on our side; retrying helps once the operator fixes it.
            throw ChannelException.transientFailure("SMTP authentication failed", e);
        } catch (MailException e) {
            throw ChannelException.transientFailure("SMTP send failed: " + e.getMessage(), e);
        }
    }
}
