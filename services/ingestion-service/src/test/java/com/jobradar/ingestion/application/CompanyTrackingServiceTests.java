package com.jobradar.ingestion.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.ingestion.application.port.CareersBoard;
import com.jobradar.ingestion.application.port.CareersPage;
import com.jobradar.ingestion.application.port.PostingPageReader;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceConfig;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.support.InMemorySourceRunStore;
import com.jobradar.ingestion.support.InMemorySourceStore;
import com.jobradar.ingestion.support.Pipeline;
import com.jobradar.starter.web.ApiException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class CompanyTrackingServiceTests {

    private static final UUID USER = UUID.fromString("0190a5b2-0000-7000-8000-0000000000aa");

    private final Pipeline p = new Pipeline();
    private final FakeConnector greenhouse = new FakeConnector("greenhouse", false);
    private final InMemorySourceStore sources = new InMemorySourceStore(
            new SourceDefinition("greenhouse:gitlab", "greenhouse", new SourceConfig(java.util.Map.of("boardToken", "gitlab")),
                    true, "PT1H", 4, null, null));
    private final InMemorySourceRunStore runs = new InMemorySourceRunStore();
    private final List<Runnable> queued = new ArrayList<>();
    private final ConnectorRegistry registry = new ConnectorRegistry(List.of(greenhouse));
    private final SourceService sourceService = new SourceService(sources, runs, registry,
            new SourceRunner(sources, runs, registry, p.ingestion, p.closer, p.clock, p.rules, queued::add), p.clock);
    private final List<URI> looked = new ArrayList<>();
    private final PostingPageReader pages = new PostingPageReader() {
        @Override
        public RawPosting read(URI url) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<CareersBoard> findBoard(URI careersPage) {
            looked.add(careersPage);
            return switch (careersPage.getHost()) {
                case "careem.com" -> Optional.of(new CareersBoard("greenhouse", "Careem"));
                case "gitlab.com" -> Optional.of(new CareersBoard("greenhouse", "gitlab"));
                default -> Optional.empty();
            };
        }

        @Override
        public CareersPage inspectCareersPage(URI careersPage) {
            List<String> emails = careersPage.getHost().equals("careem.com") || careersPage.getHost().equals("acme.com")
                    ? List.of("careers@" + careersPage.getHost())
                    : List.of();
            return new CareersPage(findBoard(careersPage), emails);
        }
    };
    private final CompanyTrackingService tracking = new CompanyTrackingService(pages, sources, sourceService);

    @Test
    void aCareersPageBecomesASourceThatIsReadRightAway() {
        CompanyTrackingService.Tracked tracked = tracking.track(USER, "https://careem.com/careers", " Careem ");

        assertThat(tracked.created()).isTrue();
        SourceDefinition source = sources.findByKey("greenhouse:careem").orElseThrow();
        assertThat(source.enabled()).isTrue();
        assertThat(source.schedule()).isEqualTo("PT6H");
        assertThat(source.config().string("boardToken")).isEqualTo("Careem");
        assertThat(source.config().string("companyName")).isEqualTo("Careem");
        assertThat(source.config().string("trackedBy")).isEqualTo(USER.toString());
        assertThat(source.config().strings("contactEmails")).containsExactly("careers@careem.com");
        assertThat(queued).hasSize(1);
        queued.removeFirst().run();
        assertThat(greenhouse.fetched).containsExactly("greenhouse:careem");
    }

    @Test
    void aBoardTheServerAlreadyReadsIsNotAddedTwice() {
        CompanyTrackingService.Tracked tracked = tracking.track(USER, "https://gitlab.com/jobs", null);

        assertThat(tracked.created()).isFalse();
        assertThat(tracked.source().source().key()).isEqualTo("greenhouse:gitlab");
        assertThat(sources.findAll()).hasSize(1);
        assertThat(queued).isEmpty();
    }

    @Test
    void aPageWithNoKnownBoardOrNoLinkIsRefusedWithAReason() {
        assertThatThrownBy(() -> tracking.track(USER, "https://acme.com/careers", null))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
                    // With no board, the addresses the page lists are still worth showing.
                    assertThat(e.getMessage()).endsWith("addresses for applicants: careers@acme.com");
                });
        assertThatThrownBy(() -> tracking.track(USER, "ftp://acme.com", null))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> tracking.track(USER, " ", null)).isInstanceOf(ApiException.class);
        assertThat(sources.findAll()).hasSize(1);
    }
}
