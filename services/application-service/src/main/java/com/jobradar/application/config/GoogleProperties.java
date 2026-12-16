package com.jobradar.application.config;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The Google Cloud OAuth client used to link a user's Gmail ({@code GOOGLE_CLIENT_ID},
 * {@code GOOGLE_CLIENT_SECRET}, {@code GOOGLE_REDIRECT_URI}) and the key that encrypts the refresh
 * tokens at rest ({@code JOBRADAR_TOKEN_ENCRYPTION_SECRET}). Secrets have no default; without them the
 * service runs and Gmail linking reports "not configured".
 */
@ConfigurationProperties("jobradar.google")
public record GoogleProperties(String clientId, String clientSecret, String redirectUri, String tokenEncryptionSecret,
        URI authorizationUri, URI tokenUri, URI revokeUri, URI gmailApi, Duration connectTimeout, Duration timeout) {

    public GoogleProperties {
        authorizationUri = authorizationUri == null ? URI.create("https://accounts.google.com/o/oauth2/v2/auth")
                : authorizationUri;
        tokenUri = tokenUri == null ? URI.create("https://oauth2.googleapis.com/token") : tokenUri;
        revokeUri = revokeUri == null ? URI.create("https://oauth2.googleapis.com/revoke") : revokeUri;
        gmailApi = gmailApi == null ? URI.create("https://gmail.googleapis.com/gmail/v1") : gmailApi;
        connectTimeout = connectTimeout == null ? Duration.ofSeconds(5) : connectTimeout;
        timeout = timeout == null ? Duration.ofSeconds(20) : timeout;
    }

    public URI redirect() {
        return redirectUri == null || redirectUri.isBlank() ? null : URI.create(redirectUri.strip());
    }
}
