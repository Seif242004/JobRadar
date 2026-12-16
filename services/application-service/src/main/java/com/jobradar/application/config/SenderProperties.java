package com.jobradar.application.config;

import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Which {@code MailSender} delivers approved email applications, and its adapter settings.
 *
 * @param sender {@code gmail} (production: the user's own account), {@code smtp} (Mailpit in docker
 *               compose) or {@code log} (writes .eml files; the safe default for a laptop)
 */
@ConfigurationProperties("jobradar.applications")
public record SenderProperties(String sender, Smtp smtp, Log log) {

    public SenderProperties {
        sender = sender == null || sender.isBlank() ? "log" : sender.strip().toLowerCase(java.util.Locale.ROOT);
        smtp = smtp == null ? new Smtp(null, null, null, null, null, null) : smtp;
        log = log == null ? new Log(null) : log;
    }

    /** @param password from the environment only; Mailpit needs none */
    public record Smtp(String host, Integer port, String username, String password, String from, Duration timeout) {
        public Smtp {
            port = port == null ? 1025 : port;
            from = from == null || from.isBlank() ? "applications@jobradar.local" : from;
            timeout = timeout == null ? Duration.ofSeconds(10) : timeout;
        }

        public boolean configured() {
            return host != null && !host.isBlank();
        }
    }

    public record Log(Path dir) {
        public Log {
            dir = dir == null ? Path.of(System.getProperty("java.io.tmpdir"), "jobradar-mail") : dir;
        }
    }
}
