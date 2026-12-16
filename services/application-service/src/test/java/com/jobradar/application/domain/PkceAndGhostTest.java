package com.jobradar.application.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.contracts.events.ApplicationStatus;
import java.security.SecureRandom;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class PkceAndGhostTest {

    @Test
    void s256ChallengeMatchesTheRfc7636Example() {
        // RFC 7636, Appendix B.
        assertThat(Pkce.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
                .isEqualTo("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM");
    }

    @Test
    void verifiersAndStatesAreLongUnpaddedBase64UrlAndUnique() {
        SecureRandom random = new SecureRandom();
        String verifier = Pkce.newVerifier(random);

        assertThat(verifier).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(Pkce.newState(random)).hasSize(43).isNotEqualTo(Pkce.newState(random));
        assertThat(Pkce.newVerifier(random)).isNotEqualTo(verifier);
    }

    @Test
    void ghostedIsSuggestedOnlyAfterThePeriodAndOnlyWhileWaiting() {
        GhostPolicy policy = new GhostPolicy(Duration.ofDays(21));
        Application application = Samples.emailApplication();
        assertThat(policy.mayMark(application, Samples.NOW.plus(Duration.ofDays(60)))).as("never sent").isFalse();

        application.transitionTo(ApplicationStatus.APPROVED, Actor.USER, null, Samples.NOW);
        application.markSent("m", Samples.NOW);

        assertThat(policy.suggests(application, Samples.NOW.plus(Duration.ofDays(21)).minusSeconds(1))).isFalse();
        assertThat(policy.suggests(application, Samples.NOW.plus(Duration.ofDays(21)))).isTrue();
        assertThat(policy.suggestedFrom(application)).isEqualTo(Samples.NOW.plus(Duration.ofDays(21)));

        application.transitionTo(ApplicationStatus.REPLIED, Actor.USER, null, Samples.NOW.plus(Duration.ofDays(22)));
        assertThat(policy.suggests(application, Samples.NOW.plus(Duration.ofDays(30)))).as("they answered").isFalse();
        assertThatThrownBy(() -> new GhostPolicy(Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aFollowUpBecomesDueAtItsTimeAndAnAnswerCancelsIt() {
        Application application = Samples.emailApplication();
        application.transitionTo(ApplicationStatus.APPLIED_MANUALLY, Actor.USER, null, Samples.NOW);
        FollowUp followUp = FollowUp.after(application, Duration.ofDays(7), Samples.NOW);

        followUp.markDue(Samples.NOW.plus(Duration.ofDays(6)));
        assertThat(followUp.status()).isEqualTo(FollowUpStatus.SCHEDULED);
        followUp.markDue(Samples.NOW.plus(Duration.ofDays(7)));
        assertThat(followUp.status()).isEqualTo(FollowUpStatus.DUE);
        followUp.cancel(Samples.NOW.plus(Duration.ofDays(8)));
        assertThat(followUp.status()).isEqualTo(FollowUpStatus.CANCELLED);
        assertThat(followUp.isOpen()).isFalse();
    }
}
