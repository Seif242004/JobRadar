package com.jobradar.application.application;

import static com.jobradar.application.application.World.USER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.application.application.port.GoogleAuthorization;
import com.jobradar.application.application.port.GoogleAuthorization.Grant;
import com.jobradar.application.domain.OAuthState;
import com.jobradar.application.domain.Pkce;
import com.jobradar.starter.web.ApiException;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class GmailLinkServiceTest {

    private final World world = new World();

    @Test
    void connectStoresASingleUseStateAndSendsOnlyThePkceChallenge() {
        URI consent = world.gmail.connect(USER);

        OAuthState pending = world.oauthStates.rows.values().iterator().next();
        String verifier = world.cipher.decrypt(pending.encryptedCodeVerifier(), USER);
        Map<String, String> query = query(consent);
        assertThat(query.get("state")).isEqualTo(pending.state());
        assertThat(query.get("code_challenge")).isEqualTo(Pkce.challenge(verifier)).isNotEqualTo(verifier);
        assertThat(pending.userId()).isEqualTo(USER);
        assertThat(pending.isExpired(World.NOW.plus(Duration.ofMinutes(10)))).isTrue();
        assertThat(pending.isExpired(World.NOW.plus(Duration.ofMinutes(9)))).isFalse();
    }

    @Test
    void theCallbackExchangesTheCodeWithTheVerifierAndStoresTheTokenEncrypted() {
        URI consent = world.gmail.connect(USER);
        String state = query(consent).get("state");
        String verifier = world.cipher.decrypt(world.oauthStates.rows.get(state).encryptedCodeVerifier(), USER);

        URI back = world.gmail.callback(state, "auth-code", null);

        assertThat(back).hasToString("http://localhost:5173/settings?gmail=linked");
        assertThat(world.google.exchanges).singleElement()
                .satisfies(e -> assertThat(e).containsExactly("auth-code", verifier));
        var link = world.gmailLinks.findById(USER).orElseThrow();
        assertThat(link.encryptedRefreshToken()).isNotEqualTo("refresh-token-1");
        assertThat(world.cipher.decrypt(link.encryptedRefreshToken(), USER)).isEqualTo("refresh-token-1");
        assertThat(world.gmail.status(USER).linked()).isTrue();
        assertThat(world.oauthStates.rows).as("single use").isEmpty();
    }

    @Test
    void aStateIsUsableOnceAndOnlyBeforeItExpires() {
        String state = query(world.gmail.connect(USER)).get("state");
        world.gmail.callback(state, "code", null);

        assertThat(world.gmail.callback(state, "code", null).toString()).endsWith("gmail=error&reason=expired");
        assertThat(world.gmail.callback("forged-state", "code", null).toString()).endsWith("reason=expired");
        assertThat(world.gmail.callback(null, "code", null).toString()).endsWith("reason=expired");

        String late = query(world.gmail.connect(USER)).get("state");
        world.clock.advance(Duration.ofMinutes(11));
        assertThat(world.gmail.callback(late, "code", null).toString()).endsWith("reason=expired");
        assertThat(world.google.exchanges).hasSize(1);
    }

    @Test
    void cancellingOnGooglesScreenLinksNothing() {
        String state = query(world.gmail.connect(USER)).get("state");

        assertThat(world.gmail.callback(state, null, "access_denied").toString()).endsWith("reason=denied");
        assertThat(world.gmailLinks.rows).isEmpty();
    }

    @Test
    void aGrantWithoutTheSendScopeIsRevokedAndNotKept() {
        world.google.grant = new Grant("refresh-x", "openid email");
        String state = query(world.gmail.connect(USER)).get("state");

        assertThat(world.gmail.callback(state, "code", null).toString()).endsWith("reason=scope-missing");
        assertThat(world.google.revoked).containsExactly("refresh-x");
        assertThat(world.gmailLinks.rows).isEmpty();
    }

    @Test
    void aFailedExchangeIsReportedToTheBrowserNotThrown() {
        world.google.exchangeFailure = new IllegalStateException("invalid_grant");
        String state = query(world.gmail.connect(USER)).get("state");

        assertThat(world.gmail.callback(state, "code", null).toString()).endsWith("reason=exchange-failed");
    }

    @Test
    void connectingNeedsTheGoogleClientAndTheEncryptionKey() {
        world.cipher.configured = false;

        assertThatThrownBy(() -> world.gmail.connect(USER))
                .satisfies(e -> assertThat(((ApiException) e).status().value()).isEqualTo(503));
        assertThat(world.gmail.status(USER).configured()).isFalse();
    }

    @Test
    void unlinkingDeletesLocallyAndRevokesAtGoogle() {
        world.gmail.callback(query(world.gmail.connect(USER)).get("state"), "code", null);

        world.gmail.unlink(USER);

        assertThat(world.gmailLinks.rows).isEmpty();
        assertThat(world.google.revoked).containsExactly("refresh-token-1");
        assertThat(world.gmail.status(USER).linked()).isFalse();
    }

    @Test
    void relinkingReplacesTheToken() {
        world.gmail.callback(query(world.gmail.connect(USER)).get("state"), "code", null);
        world.google.grant = new Grant("refresh-token-2", GoogleAuthorization.GMAIL_SEND_SCOPE + " openid");

        world.gmail.callback(query(world.gmail.connect(USER)).get("state"), "code-2", null);

        assertThat(world.cipher.decrypt(world.gmailLinks.rows.get(USER).encryptedRefreshToken(), USER))
                .isEqualTo("refresh-token-2");
    }

    private static Map<String, String> query(URI uri) {
        return java.util.Arrays.stream(uri.getRawQuery().split("&")).map(p -> p.split("=", 2))
                .collect(Collectors.toMap(p -> p[0], p -> java.net.URLDecoder.decode(p[1],
                        java.nio.charset.StandardCharsets.UTF_8)));
    }
}
