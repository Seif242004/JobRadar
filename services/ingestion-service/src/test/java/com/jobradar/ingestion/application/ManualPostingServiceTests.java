package com.jobradar.ingestion.application;

import static com.jobradar.ingestion.support.Postings.raw;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.contracts.events.Freshness;
import com.jobradar.contracts.events.PostingIngested;
import com.jobradar.ingestion.application.port.PageReadException;
import com.jobradar.ingestion.domain.ManualSource;
import com.jobradar.ingestion.domain.Posting;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.support.InMemoryIdempotencyStore;
import com.jobradar.ingestion.support.NoTransactions;
import com.jobradar.ingestion.support.Pipeline;
import com.jobradar.ingestion.support.Sources;
import com.jobradar.starter.web.ApiException;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class ManualPostingServiceTests {

    private final Pipeline p = new Pipeline();
    private final List<URI> read = new ArrayList<>();
    private RawPosting page = raw(ManualSource.SOURCE, ManualSource.urlId("https://acme.com/careers/1"), "Acme",
            "Backend Engineer", "https://acme.com/careers/1");
    private final ManualPostingService service = new ManualPostingService(url -> {
        read.add(url);
        return page;
    }, p.postings, p.ingestion, new InMemoryIdempotencyStore(), NoTransactions.template(), p.clock);
    private final UUID user = UUID.randomUUID();

    private static ManualPostingRequest byUrl(String url) {
        return new ManualPostingRequest(url, null, null, null, null);
    }

    @Test
    void aLinkIsReadAndStoredAsAHotPostingOfTheUser() {
        ManualPostingResult result = service.submit(user, null, byUrl("https://acme.com/careers/1"));

        assertThat(result.created()).isTrue();
        assertThat(result.posting().submittedBy()).isEqualTo(user);
        assertThat(result.posting().source()).isEqualTo(ManualSource.SOURCE);
        assertThat(read).containsExactly(URI.create("https://acme.com/careers/1"));
        assertThat(p.events.of(PostingIngested.class).getFirst().freshness()).isEqualTo(Freshness.HOT);
    }

    @Test
    void aLinkWeAlreadyHoldIsNotFetched() {
        p.ingestion.ingest(Sources.of("gmail:alerts", "gmail", java.util.Map.of()), List.of(new RawPosting("gmail",
                "linkedin:5", "Acme", "Backend Engineer", "Cairo", null, null, ApplyChannel.WEB,
                "https://www.linkedin.com/jobs/view/5", null, null, null)));
        Posting known = p.postings.all().getFirst();

        ManualPostingResult result = service.submit(user, null, byUrl("https://www.linkedin.com/jobs/view/5/?utm_source=share"));

        assertThat(result.created()).isFalse();
        assertThat(result.posting().id()).isEqualTo(known.id());
        assertThat(read).isEmpty();
    }

    @Test
    void pastedTextIsParsed() {
        ManualPostingResult result = service.submit(user, null, new ManualPostingRequest(null,
                "We're hiring: QA Engineer\nLocation: Giza\nSend your CV to jobs@paymob.com", "Paymob", null, null));

        Posting posting = result.posting();
        assertThat(posting.title()).isEqualTo("QA Engineer");
        assertThat(posting.companyName()).isEqualTo("Paymob");
        assertThat(posting.location()).isEqualTo("Giza");
        assertThat(posting.applyChannel()).isEqualTo(ApplyChannel.EMAIL);
        assertThat(posting.applyEmail()).isEqualTo("jobs@paymob.com");
        assertThat(posting.externalId()).startsWith("text:");
    }

    @Test
    void theSameTextTwiceIsOnePosting() {
        ManualPostingRequest text = new ManualPostingRequest(null, "Title: Data Analyst\nCompany: Acme", null, null, null);

        ManualPostingResult first = service.submit(user, null, text);
        ManualPostingResult second = service.submit(user, null, text);

        assertThat(second.posting().id()).isEqualTo(first.posting().id());
        assertThat(second.created()).isFalse();
    }

    @Test
    void anIdempotencyKeyReplaysTheFirstAnswer() {
        ManualPostingResult first = service.submit(user, "key-1", byUrl("https://acme.com/careers/1"));
        page = raw(ManualSource.SOURCE, "other", "Other", "Other", "https://other.com/1");

        ManualPostingResult replay = service.submit(user, "key-1", byUrl("https://acme.com/careers/1"));

        assertThat(replay.posting().id()).isEqualTo(first.posting().id());
        assertThat(replay.created()).isTrue();
        assertThat(read).hasSize(1);
    }

    @Test
    void anIdempotencyKeyReusedForAnotherRequestIsRejected() {
        service.submit(user, "key-1", byUrl("https://acme.com/careers/1"));

        assertThatThrownBy(() -> service.submit(user, "key-1", byUrl("https://acme.com/careers/2")))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.status()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT));
    }

    @Test
    void anIdempotencyKeyExpiresAfterTheReplayWindow() {
        service.submit(user, "key-1", byUrl("https://acme.com/careers/1"));
        p.clock.advance(ManualPostingService.REPLAY_WINDOW.plus(Duration.ofMinutes(1)));

        ManualPostingResult later = service.submit(user, "key-1", new ManualPostingRequest(null, "Title: Designer", null, null, null));

        assertThat(later.posting().title()).isEqualTo("Designer");
    }

    @Test
    void keysAreScopedToTheUser() {
        service.submit(user, "key-1", byUrl("https://acme.com/careers/1"));

        ManualPostingResult other = service.submit(UUID.randomUUID(), "key-1",
                new ManualPostingRequest(null, "Title: Designer", null, null, null));

        assertThat(other.posting().title()).isEqualTo("Designer");
    }

    @Test
    void invalidRequestsAreRejected() {
        assertBadRequest(new ManualPostingRequest(null, null, null, null, null));
        assertBadRequest(new ManualPostingRequest("https://acme.com/1", "text too", null, null, null));
        assertBadRequest(byUrl("ftp://acme.com/1"));
        assertBadRequest(byUrl("not a link"));
        assertBadRequest(new ManualPostingRequest(null, "Title: X", null, null, "javascript:alert(1)"));
        assertBadRequest(new ManualPostingRequest(null, "x".repeat(50_001), null, null, null));
    }

    @Test
    void textWithoutATitleIsUnreadable() {
        assertThatThrownBy(() -> service.submit(user, null, new ManualPostingRequest(null, "https://acme.com/x", null, null, null)))
                .isInstanceOfSatisfying(PageReadException.class,
                        e -> assertThat(e.reason()).isEqualTo(PageReadException.Reason.UNREADABLE));
    }

    private void assertBadRequest(ManualPostingRequest request) {
        assertThatThrownBy(() -> service.submit(user, null, request))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST));
    }
}
