package com.jobradar.application.infra.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.jobradar.application.application.port.MailDeliveryException;
import com.jobradar.application.application.port.MailSender.Readiness;
import com.jobradar.application.domain.OutgoingEmail;
import jakarta.mail.internet.MimeMessage;
import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

class SendersTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-16T10:00:00Z"), ZoneOffset.UTC);
    private static final OutgoingEmail EMAIL = new OutgoingEmail(null, "jobs@acme.example", "Application",
            "Body", "CV.pdf", new byte[] {1, 2, 3}, Map.of());

    @Test
    void theLogSenderWritesTheCompleteMessageToAFile(@TempDir Path dir) throws Exception {
        LogMailSender sender = new LogMailSender(dir.resolve("mail"), CLOCK);

        String id = sender.send(UUID.randomUUID(), EMAIL);

        Path file = dir.resolve("mail").resolve(id + ".eml");
        assertThat(file).exists();
        MimeMessage parsed = MimeMessagesTest.parse(Files.readAllBytes(file));
        assertThat(parsed.getSubject()).isEqualTo("Application");
        assertThat(sender.readiness(UUID.randomUUID())).isEqualTo(Readiness.READY);
        assertThat(sender.name()).isEqualTo("log");
    }

    @Test
    void theSmtpSenderHandsTheMessageToSpringMailAndReturnsItsMessageId() throws Exception {
        JavaMailSender mail = mock(JavaMailSender.class);
        SmtpMailSender sender = new SmtpMailSender(mail, "applications@jobradar.local", true, CLOCK);

        String id = sender.send(UUID.randomUUID(), EMAIL);

        ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mail).send(sent.capture());
        assertThat(sent.getValue().getMessageID()).isEqualTo(id);
        assertThat(sent.getValue().getFrom()[0].toString()).isEqualTo("applications@jobradar.local");
    }

    @Test
    void smtpFailuresAreClassifiedForTheDoubleSendGuard() {
        JavaMailSender mail = mock(JavaMailSender.class);
        SmtpMailSender sender = new SmtpMailSender(mail, "a@jobradar.local", true, CLOCK);

        willThrow(new MailSendException("refused")).given(mail).send(any(MimeMessage.class));
        assertThatThrownBy(() -> sender.send(UUID.randomUUID(), EMAIL))
                .isInstanceOfSatisfying(MailDeliveryException.class,
                        e -> assertThat(e.kind()).isEqualTo(MailDeliveryException.Kind.FAILED));

        willThrow(new MailSendException("slow", new SocketTimeoutException("read timed out")))
                .given(mail).send(any(MimeMessage.class));
        assertThatThrownBy(() -> sender.send(UUID.randomUUID(), EMAIL))
                .isInstanceOfSatisfying(MailDeliveryException.class,
                        e -> assertThat(e.kind()).isEqualTo(MailDeliveryException.Kind.UNCERTAIN));
    }

    @Test
    void smtpWithoutAHostIsNotConfigured() {
        assertThat(new SmtpMailSender(mock(JavaMailSender.class), "a@b.c", false, CLOCK).readiness(UUID.randomUUID()))
                .isEqualTo(Readiness.NOT_CONFIGURED);
    }
}
