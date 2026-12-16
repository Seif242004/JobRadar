package com.jobradar.tailoring.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.contracts.events.Band;
import com.jobradar.contracts.events.CvTailored;
import com.jobradar.contracts.events.MatchScored;
import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.application.AutoTailoring.Outcome;
import com.jobradar.tailoring.application.port.DownstreamException;
import com.jobradar.tailoring.application.port.RenderedPdf;
import com.jobradar.tailoring.domain.CvVersionStatus;
import com.jobradar.tailoring.domain.Posting;
import com.jobradar.tailoring.domain.TailorPolicy;
import com.jobradar.tailoring.domain.TailorTrigger;
import com.jobradar.tailoring.domain.profile.Profile;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AutoTailoringTest {

    private final Harness harness = new Harness();
    private final AutoTailoring auto = harness.autoTailoring(60);

    private static MatchScored match(Band band, Double fit, boolean eligible) {
        return new MatchScored(Fixtures.USER, Fixtures.POSTING, eligible, fit, 0.8, band, 0.9, "test", 5);
    }

    private static MatchScored hot() {
        return match(Band.HOT, 82.0, true);
    }

    @Test
    void aHotMatchIsTailoredAutomatically() {
        harness.chat.reply("{\"bulletIds\": [\"b1\", \"b2\", \"b3\"], \"headlineId\": null}");

        assertThat(auto.onMatchScored(hot())).isEqualTo(Outcome.TAILORED);

        assertThat(harness.versions.rows.values()).singleElement().satisfies(v -> {
            assertThat(v.status()).isEqualTo(CvVersionStatus.READY);
            assertThat(v.trigger()).isEqualTo(TailorTrigger.AUTO);
        });
        assertThat(harness.events).singleElement().isInstanceOf(CvTailored.class);
    }

    @Test
    void weakOrIneligibleMatchesAreSkippedWithoutAnyCall() {
        assertThat(auto.onMatchScored(match(Band.WARM, 59.0, true))).isEqualTo(Outcome.NOT_STRONG_ENOUGH);
        assertThat(auto.onMatchScored(match(Band.BACKLOG, 90.0, true))).isEqualTo(Outcome.NOT_STRONG_ENOUGH);
        assertThat(auto.onMatchScored(match(Band.HOT, 90.0, false))).isEqualTo(Outcome.NOT_STRONG_ENOUGH);
        assertThat(harness.versions.rows).isEmpty();
        assertThat(harness.chat.prompts).isEmpty();
    }

    @Test
    void aWarmMatchAtTheConfiguredFitIsTailored() {
        harness.chat.reply("{\"bulletIds\": [\"b1\", \"b2\", \"b3\"], \"headlineId\": null}");
        assertThat(auto.onMatchScored(match(Band.WARM, 60.0, true))).isEqualTo(Outcome.TAILORED);
    }

    @Test
    void aSecondMatchScoredForTheSamePostingDoesNotTailorAgain() {
        harness.chat.reply("{\"bulletIds\": [\"b1\", \"b2\", \"b3\"], \"headlineId\": null}");
        auto.onMatchScored(hot());

        assertThat(auto.onMatchScored(hot())).isEqualTo(Outcome.ALREADY_TAILORED);
        assertThat(harness.versions.rows).hasSize(1);
    }

    @Test
    void aStalePendingVersionDoesNotBlockANewRun() {
        CvVersion stale = CvVersion.pending(Fixtures.id("5a1e"), Fixtures.USER, Fixtures.posting(), null,
                TailorTrigger.AUTO, Fixtures.NOW.minus(Duration.ofHours(1)));
        harness.versions.insert(stale);
        harness.chat.reply("{\"bulletIds\": [\"b1\", \"b2\", \"b3\"], \"headlineId\": null}");

        assertThat(auto.onMatchScored(hot())).isEqualTo(Outcome.TAILORED);
    }

    @Test
    void missingProfileBulletsOrPostingEndTheRunQuietly() {
        harness.profiles.clear();
        assertThat(auto.onMatchScored(hot())).isEqualTo(Outcome.NO_PROFILE);

        harness.profiles.put(Fixtures.USER, new Profile(Fixtures.USER, Fixtures.header(),
                List.of(Fixtures.bullets().getLast()), List.of(), List.of()));
        assertThat(auto.onMatchScored(hot())).isEqualTo(Outcome.NO_CONFIRMED_BULLETS);

        harness.profiles.put(Fixtures.USER, Fixtures.profile());
        harness.postings.clear();
        assertThat(auto.onMatchScored(hot())).isEqualTo(Outcome.POSTING_GONE);

        Posting p = Fixtures.posting();
        harness.postings.put(p.id(), new Posting(p.id(), p.title(), p.companyName(), p.location(), p.description(),
                Fixtures.NOW));
        assertThat(auto.onMatchScored(hot())).isEqualTo(Outcome.POSTING_GONE);
        assertThat(harness.versions.rows).isEmpty();
    }

    @Test
    void aCvThatCannotFitIsRecordedAsFailedAndNotRetried() {
        Harness tooLong = new Harness(document -> new RenderedPdf(new byte[0], 2, "fake"));
        tooLong.chat.reply("{\"bulletIds\": [\"b1\", \"b2\", \"b3\"], \"headlineId\": null}");

        assertThat(tooLong.autoTailoring(60).onMatchScored(hot())).isEqualTo(Outcome.FAILED);
        assertThat(tooLong.versions.rows.values()).singleElement().extracting(CvVersion::status)
                .isEqualTo(CvVersionStatus.FAILED);
    }

    @Test
    void anUnavailableServicePropagatesSoTheConsumerRetries() {
        harness.profiles.clear();
        AutoTailoring broken = new AutoTailoring(new TailorPolicy(60), harness.versions,
                id -> {
                    throw new DownstreamException("profile-service", DownstreamException.UNAVAILABLE, "down");
                }, id -> Optional.empty(), harness.runner, harness.tx, harness.settings, Fixtures.CLOCK);
        assertThatThrownBy(() -> broken.onMatchScored(hot())).isInstanceOf(DownstreamException.class);
    }
}
