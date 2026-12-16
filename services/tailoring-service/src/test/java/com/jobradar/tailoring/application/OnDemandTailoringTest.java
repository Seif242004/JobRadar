package com.jobradar.tailoring.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.starter.web.ApiException;
import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.application.port.DownstreamException;
import com.jobradar.tailoring.application.port.RenderedPdf;
import com.jobradar.tailoring.application.port.TailorRequestStore;
import com.jobradar.tailoring.domain.CvVersionStatus;
import com.jobradar.tailoring.domain.TailorTrigger;
import com.jobradar.tailoring.domain.profile.Profile;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class OnDemandTailoringTest {

    private static final String SELECTION = "{\"bulletIds\": [\"b1\", \"b2\", \"b3\"], \"headlineId\": null}";

    private final Harness harness = new Harness();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @AfterEach
    void stop() {
        executor.shutdownNow();
    }

    private OnDemandTailoring service(Harness h, Executor runOn, Duration timeout) {
        TailoringSettings s = h.settings;
        return new OnDemandTailoring(id -> Optional.ofNullable(h.profiles.get(id)),
                id -> Optional.ofNullable(h.postings.get(id)), h.versions, h.requests, h.runner, runOn, h.tx,
                new TailoringSettings(timeout, s.pendingStaleAfter(), s.atsCacheTtl(), s.idempotencyWindow(),
                        s.maxMissingKeywords()), Fixtures.CLOCK);
    }

    private OnDemandTailoring service() {
        return service(harness, executor, Duration.ofSeconds(30));
    }

    private static HttpStatus statusOf(Throwable e) {
        return ((ApiException) e).status();
    }

    @Test
    void aRunThatFinishesInTimeAnswersTheReadyVersion() {
        harness.chat.reply(SELECTION);

        OnDemandTailoring.Result result = service().tailor(Fixtures.USER, "key-1", Fixtures.POSTING, null);

        assertThat(result.completed()).isTrue();
        assertThat(result.replayed()).isFalse();
        assertThat(result.version().status()).isEqualTo(CvVersionStatus.READY);
        assertThat(result.version().trigger()).isEqualTo(TailorTrigger.ON_DEMAND);
    }

    @Test
    void theSameKeyAndBodyReplaysTheFirstResultWithoutTailoringAgain() {
        harness.chat.reply(SELECTION);
        OnDemandTailoring service = service();
        UUID first = service.tailor(Fixtures.USER, "key-1", Fixtures.POSTING, null).version().id();

        OnDemandTailoring.Result again = service.tailor(Fixtures.USER, " key-1 ", Fixtures.POSTING, null);

        assertThat(again.replayed()).isTrue();
        assertThat(again.version().id()).isEqualTo(first);
        assertThat(harness.versions.rows).hasSize(1);
        assertThat(harness.chat.prompts).hasSize(1);
    }

    @Test
    void aKeyReusedForAnotherRequestIsRejected() {
        harness.chat.reply(SELECTION);
        OnDemandTailoring service = service();
        service.tailor(Fixtures.USER, "key-1", Fixtures.POSTING, null);

        assertThatThrownBy(() -> service.tailor(Fixtures.USER, "key-1", Fixtures.POSTING, Fixtures.BACKEND_CV))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
                    assertThat(e.type().toString()).endsWith("idempotency-key-reused");
                });
    }

    @Test
    void withoutAKeyEveryRequestTailorsAgain() {
        harness.chat.reply(SELECTION).reply(SELECTION);
        OnDemandTailoring service = service();
        service.tailor(Fixtures.USER, null, Fixtures.POSTING, null);
        service.tailor(Fixtures.USER, "  ", Fixtures.POSTING, null);
        assertThat(harness.versions.rows).hasSize(2);
        assertThat(harness.requests.rows).isEmpty();
    }

    @Test
    void aRequestThatLosesTheRaceForItsKeyAnswersTheWinnersVersion() {
        CvVersion winner = CvVersion.pending(Fixtures.id("771"), Fixtures.USER, Fixtures.posting(), null,
                TailorTrigger.ON_DEMAND, Fixtures.NOW);
        harness.versions.insert(winner);
        harness.requests.raceWinner = new TailorRequestStore.Stored(OnDemandTailoring.sha256(Fixtures.POSTING + "|null"),
                winner.id());

        OnDemandTailoring.Result result = service().tailor(Fixtures.USER, "key-1", Fixtures.POSTING, null);

        assertThat(result.replayed()).isTrue();
        assertThat(result.version().id()).isEqualTo(winner.id());
        assertThat(harness.chat.prompts).isEmpty();
    }

    @Test
    void aSlowRunAnswersPendingAndCarriesOnInTheBackground() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        harness.chat.reply(p -> {
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return SELECTION;
        });

        OnDemandTailoring.Result result = service(harness, executor, Duration.ofMillis(50))
                .tailor(Fixtures.USER, "key-1", Fixtures.POSTING, null);

        assertThat(result.completed()).isFalse();
        assertThat(result.version().status()).isEqualTo(CvVersionStatus.PENDING);
        release.countDown();
        executor.shutdown();
        assertThat(executor.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        assertThat(harness.versions.find(result.version().id())).get().extracting(CvVersion::status)
                .isEqualTo(CvVersionStatus.READY);
    }

    @Test
    void unknownProfilePostingOrBaseCvAre404() {
        OnDemandTailoring service = service();
        assertThatThrownBy(() -> service.tailor(Fixtures.USER, null, Fixtures.id("404"), null))
                .satisfies(e -> assertThat(statusOf(e)).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> service.tailor(Fixtures.USER, null, Fixtures.POSTING, Fixtures.id("bad")))
                .satisfies(e -> assertThat(statusOf(e)).isEqualTo(HttpStatus.NOT_FOUND))
                .hasMessageContaining("Base CV");
        assertThatThrownBy(() -> service.tailor(Fixtures.id("0e3"), null, Fixtures.POSTING, null))
                .satisfies(e -> assertThat(statusOf(e)).isEqualTo(HttpStatus.NOT_FOUND));
        assertThat(harness.versions.rows).isEmpty();
    }

    @Test
    void aProfileWithoutConfirmedBulletsIs422() {
        harness.profiles.put(Fixtures.USER, new Profile(Fixtures.USER, Fixtures.header(), List.of(), List.of(),
                List.of()));
        assertThatThrownBy(() -> service().tailor(Fixtures.USER, null, Fixtures.POSTING, null))
                .satisfies(e -> assertThat(statusOf(e)).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT));
    }

    @Test
    void anUnavailableDependencyIs503() {
        OnDemandTailoring service = new OnDemandTailoring(id -> {
            throw new DownstreamException("profile-service", DownstreamException.UNAVAILABLE, "down");
        }, id -> Optional.empty(), harness.versions, harness.requests, harness.runner, executor, harness.tx,
                harness.settings, Fixtures.CLOCK);
        assertThatThrownBy(() -> service.tailor(Fixtures.USER, null, Fixtures.POSTING, null))
                .satisfies(e -> assertThat(statusOf(e)).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    void aCvThatCannotFitIs422AndTheVersionIsFailed() {
        Harness tooLong = new Harness(document -> new RenderedPdf(new byte[0], 2, "fake"));
        tooLong.chat.reply(SELECTION);
        assertThatThrownBy(() -> service(tooLong, executor, Duration.ofSeconds(30))
                .tailor(Fixtures.USER, null, Fixtures.POSTING, null))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
                    assertThat(e.type().toString()).endsWith("cv-does-not-fit");
                });
        assertThat(tooLong.versions.rows.values()).singleElement().extracting(CvVersion::status)
                .isEqualTo(CvVersionStatus.FAILED);
    }
}
