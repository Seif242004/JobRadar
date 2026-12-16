package com.jobradar.application.infra.mail;

import com.jobradar.application.application.port.MailDeliveryException;
import com.jobradar.application.application.port.MailSender;
import com.jobradar.application.domain.OutgoingEmail;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Demo and local-development sender: nothing leaves the machine. Each email is written as a complete
 * {@code .eml} file (open it in any mail client to see exactly what Gmail would have sent) and a single
 * log line records that it happened, without the body or the recipient in full.
 */
public final class LogMailSender implements MailSender {

    private static final Logger log = LoggerFactory.getLogger(LogMailSender.class);

    private final Path directory;
    private final Clock clock;

    public LogMailSender(Path directory, Clock clock) {
        this.directory = directory;
        this.clock = clock;
    }

    @Override
    public String name() {
        return "log";
    }

    @Override
    public Readiness readiness(UUID userId) {
        return Readiness.READY;
    }

    @Override
    public String send(UUID userId, OutgoingEmail email) {
        String messageId = "log-" + UUID.randomUUID();
        byte[] mime = MimeMessages.render(email, "jobradar@localhost", clock.instant());
        try {
            Files.createDirectories(directory);
            Path file = directory.resolve(messageId + ".eml");
            Files.write(file, mime);
            log.info("Log sender wrote application email {} ({} bytes, attachment {} bytes) to {}", messageId,
                    mime.length, email.hasAttachment() ? email.attachment().length : 0, file);
        } catch (IOException e) {
            throw new MailDeliveryException(MailDeliveryException.Kind.FAILED, "could not write the email file", e);
        }
        return messageId;
    }

    Path directory() {
        return directory;
    }
}
