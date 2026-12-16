package com.jobradar.notification.infra.channel.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.notification.application.ChannelException;
import com.jobradar.notification.application.OutboundMessage;
import com.jobradar.notification.application.port.ChannelSender.Destination;
import com.jobradar.notification.domain.NotificationKind;
import java.net.URI;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;

class EmailSenderTest {

    final FakeSmtpServer smtp = newServer();

    @AfterEach
    void stop() throws Exception {
        smtp.close();
    }

    @Test
    void sendsAPlainTextMailWithTheLinkAndWhyItCame() throws Exception {
        sender(smtp.port()).send(message(), Destination.of("sara@example.com"));

        assertThat(smtp.recipients()).containsExactly("sara@example.com");
        String raw = smtp.messages().getFirst();
        assertThat(raw).contains("From: JobRadar <notifications@jobradar.local>", "To: sara@example.com",
                "Subject: Your morning digest", "2 new hot matches",
                "Open in JobRadar: https://app.jobradar.dev/matches", EmailSender.FOOTER);
    }

    @Test
    void anUnreachableServerIsRetried() throws Exception {
        int closedPort = smtp.port();
        smtp.close();

        assertThatThrownBy(() -> sender(closedPort).send(message(), Destination.of("sara@example.com")))
                .isInstanceOfSatisfying(ChannelException.class, e -> assertThat(e.permanent()).isFalse());
    }

    @Test
    void withoutSmtpTheChannelIsOff() {
        EmailSender off = new EmailSender(null, "x@example.com");

        assertThat(off.configured()).isFalse();
        assertThatThrownBy(() -> off.send(message(), Destination.of("sara@example.com")))
                .isInstanceOfSatisfying(ChannelException.class, e -> assertThat(e.permanent()).isTrue());
    }

    private static EmailSender sender(int port) {
        JavaMailSenderImpl mail = new JavaMailSenderImpl();
        mail.setHost("localhost");
        mail.setPort(port);
        mail.getJavaMailProperties().put("mail.smtp.connectiontimeout", "2000");
        mail.getJavaMailProperties().put("mail.smtp.timeout", "2000");
        return new EmailSender(mail, "JobRadar <notifications@jobradar.local>");
    }

    private static OutboundMessage message() {
        return new OutboundMessage(UUID.randomUUID(), NotificationKind.DIGEST, "Your morning digest",
                "2 new hot matches and 1 warm match since yesterday", URI.create("https://app.jobradar.dev/matches"));
    }

    private static FakeSmtpServer newServer() {
        try {
            return new FakeSmtpServer();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
