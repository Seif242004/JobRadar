package com.jobradar.application.config;

import com.jobradar.application.application.port.GmailLinkRepository;
import com.jobradar.application.application.port.MailSender;
import com.jobradar.application.application.port.TokenCipher;
import com.jobradar.application.infra.crypto.AesGcmTokenCipher;
import com.jobradar.application.infra.google.GmailApiSender;
import com.jobradar.application.infra.google.GoogleOAuthClient;
import com.jobradar.application.infra.mail.LogMailSender;
import com.jobradar.application.infra.mail.SmtpMailSender;
import java.net.http.HttpClient;
import java.time.Clock;
import java.util.Properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import tools.jackson.databind.json.JsonMapper;

/**
 * Google OAuth, token encryption and the one {@link MailSender} chosen by
 * {@code jobradar.applications.sender}. Gmail linking is wired whatever the sender, so a user can link
 * their account before the instance switches to {@code gmail}.
 */
@Configuration(proxyBeanMethods = false)
public class MailConfiguration {

    private static final Logger log = LoggerFactory.getLogger(MailConfiguration.class);

    @Bean
    HttpClient googleHttpClient(GoogleProperties google) {
        // Never follow redirects with a bearer token on the request.
        return HttpClient.newBuilder().connectTimeout(google.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    @Bean
    GoogleOAuthClient googleOAuthClient(GoogleProperties google, HttpClient googleHttpClient, JsonMapper json) {
        return new GoogleOAuthClient(new GoogleOAuthClient.Settings(google.clientId(), google.clientSecret(),
                google.redirect(), google.authorizationUri(), google.tokenUri(), google.revokeUri(), google.timeout()),
                googleHttpClient, json);
    }

    @Bean
    TokenCipher tokenCipher(GoogleProperties google) {
        return new AesGcmTokenCipher(google.tokenEncryptionSecret());
    }

    @Bean
    MailSender mailSender(SenderProperties properties, GoogleProperties google, GoogleOAuthClient oauth,
            GmailLinkRepository links, TokenCipher cipher, HttpClient googleHttpClient, JsonMapper json, Clock clock) {
        MailSender sender = switch (properties.sender()) {
            case "gmail" -> new GmailApiSender(oauth, links, cipher, googleHttpClient, json, google.gmailApi(),
                    google.timeout(), clock);
            case "smtp" -> new SmtpMailSender(javaMailSender(properties.smtp()), properties.smtp().from(),
                    properties.smtp().configured(), clock);
            case "log" -> new LogMailSender(properties.log().dir(), clock);
            default -> throw new IllegalStateException("jobradar.applications.sender must be gmail, smtp or log, was "
                    + properties.sender());
        };
        log.info("Application emails are delivered by the {} sender", sender.name());
        return sender;
    }

    private static JavaMailSenderImpl javaMailSender(SenderProperties.Smtp smtp) {
        JavaMailSenderImpl mail = new JavaMailSenderImpl();
        mail.setHost(smtp.host());
        mail.setPort(smtp.port());
        mail.setUsername(smtp.username());
        mail.setPassword(smtp.password());
        mail.setDefaultEncoding("UTF-8");
        Properties props = mail.getJavaMailProperties();
        String millis = String.valueOf(smtp.timeout().toMillis());
        props.setProperty("mail.smtp.connectiontimeout", millis);
        props.setProperty("mail.smtp.timeout", millis);
        props.setProperty("mail.smtp.writetimeout", millis);
        if (smtp.username() != null && !smtp.username().isBlank()) {
            props.setProperty("mail.smtp.auth", "true");
            props.setProperty("mail.smtp.starttls.enable", "true");
        }
        return mail;
    }
}
