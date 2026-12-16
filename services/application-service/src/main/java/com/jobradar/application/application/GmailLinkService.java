package com.jobradar.application.application;

import com.jobradar.application.application.port.GmailLinkRepository;
import com.jobradar.application.application.port.GoogleAuthorization;
import com.jobradar.application.application.port.GoogleAuthorization.Grant;
import com.jobradar.application.application.port.MailSender;
import com.jobradar.application.application.port.OAuthStateRepository;
import com.jobradar.application.application.port.TokenCipher;
import com.jobradar.application.application.view.GmailStatusView;
import com.jobradar.application.domain.GmailLink;
import com.jobradar.application.domain.OAuthState;
import com.jobradar.application.domain.Pkce;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Links a user's own Gmail for sending (OAuth 2.0 authorization code + PKCE, scope {@code gmail.send}
 * only: JobRadar can send as the user but cannot read a single email).
 *
 * <ol>
 *   <li>{@link #connect}: a fresh {@code state} and PKCE verifier are stored; the consent URL carries the
 *       state and the verifier's S256 challenge.
 *   <li>Google redirects the browser to the public callback with {@code code} and {@code state}. The
 *       callback has no JWT: the single-use, short-lived state is what identifies the user.
 *   <li>{@link #callback}: the code is exchanged with the verifier and the refresh token is stored
 *       encrypted. The browser goes back to the web app.
 * </ol>
 */
@Service
public class GmailLinkService {

    private static final Logger log = LoggerFactory.getLogger(GmailLinkService.class);

    private final GmailLinkRepository links;
    private final OAuthStateRepository states;
    private final GoogleAuthorization google;
    private final TokenCipher cipher;
    private final MailSender mailer;
    private final ApplicationSettings settings;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public GmailLinkService(GmailLinkRepository links, OAuthStateRepository states, GoogleAuthorization google,
            TokenCipher cipher, MailSender mailer, ApplicationSettings settings, Clock clock) {
        this.links = links;
        this.states = states;
        this.google = google;
        this.cipher = cipher;
        this.mailer = mailer;
        this.settings = settings;
        this.clock = clock;
    }

    public boolean configured() {
        return google.configured() && cipher.configured();
    }

    /** The Google consent URL for this user; the web app sends the browser there. */
    @Transactional
    public URI connect(UUID userId) {
        if (!configured()) {
            throw Problems.gmailNotConfigured();
        }
        Instant now = clock.instant();
        String state = Pkce.newState(random);
        String verifier = Pkce.newVerifier(random);
        states.save(new OAuthState(state, userId, cipher.encrypt(verifier, userId), now,
                now.plus(settings.oauthStateTtl())));
        return google.consentUrl(state, Pkce.challenge(verifier));
    }

    /**
     * Finishes the consent and returns where the browser goes next: the web app with
     * {@code ?gmail=linked} or {@code ?gmail=error&reason=...}. Never throws to the browser.
     */
    @Transactional
    public URI callback(String state, String code, String error) {
        Optional<OAuthState> pending = state == null ? Optional.empty() : states.findById(state);
        pending.ifPresent(states::delete);   // single use, whatever happens next
        if (pending.isEmpty() || pending.get().isExpired(clock.instant())) {
            return back("error", "expired");
        }
        if (error != null || code == null || code.isBlank()) {
            // The user pressed Cancel on Google's consent screen, or Google reported an error.
            return back("error", "denied");
        }
        if (!configured()) {
            return back("error", "not-configured");
        }
        UUID userId = pending.get().userId();
        Grant grant;
        try {
            grant = google.exchange(code, cipher.decrypt(pending.get().encryptedCodeVerifier(), userId));
        } catch (RuntimeException e) {
            log.warn("Gmail code exchange failed for user {}: {}", userId, e.getMessage());
            return back("error", "exchange-failed");
        }
        if (grant.refreshToken() == null || !grantsSend(grant.scope())) {
            // Without the send scope (the user unticked it) the link would be useless; do not keep the token.
            google.revoke(grant.refreshToken());
            return back("error", "scope-missing");
        }
        String encrypted = cipher.encrypt(grant.refreshToken(), userId);
        Instant now = clock.instant();
        links.findById(userId).ifPresentOrElse(
                existing -> {
                    existing.relink(encrypted, grant.scope(), now);
                    links.save(existing);
                },
                () -> links.save(new GmailLink(userId, encrypted, grant.scope(), now)));
        log.info("Gmail linked for user {}", userId);
        return back("linked", null);
    }

    /** Unlinks locally (always) and revokes the grant at Google (best effort). */
    @Transactional
    public void unlink(UUID userId) {
        links.findById(userId).ifPresent(link -> {
            links.deleteById(userId);
            revokeQuietly(link);
            log.info("Gmail unlinked for user {}", userId);
        });
    }

    @Transactional(readOnly = true)
    public GmailStatusView status(UUID userId) {
        Optional<GmailLink> link = links.findById(userId);
        return new GmailStatusView(link.isPresent(), link.map(GmailLink::linkedAt).orElse(null),
                link.map(GmailLink::scope).orElse(null), configured(), mailer.name());
    }

    /** For erasure: revoke without failing the deletion. */
    void revokeQuietly(GmailLink link) {
        try {
            google.revoke(cipher.decrypt(link.encryptedRefreshToken(), link.userId()));
        } catch (RuntimeException e) {
            log.warn("Could not revoke the Gmail grant of user {}: {}", link.userId(), e.getMessage());
        }
    }

    static boolean grantsSend(String scope) {
        return scope != null && Arrays.asList(scope.split(" ")).contains(GoogleAuthorization.GMAIL_SEND_SCOPE);
    }

    private URI back(String result, String reason) {
        String base = settings.gmailLinkedRedirect().toString();
        StringBuilder uri = new StringBuilder(base).append(base.contains("?") ? '&' : '?')
                .append("gmail=").append(URLEncoder.encode(result, StandardCharsets.UTF_8));
        if (reason != null) {
            uri.append("&reason=").append(URLEncoder.encode(reason, StandardCharsets.UTF_8));
        }
        return URI.create(uri.toString());
    }
}
