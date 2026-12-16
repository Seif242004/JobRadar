package com.jobradar.tailoring.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.domain.TailorTrigger;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class CvVersionQueriesTest {

    private static final UUID OTHER_USER = Fixtures.id("0f0f");

    private final Harness harness = new Harness();
    private final CvVersionQueries queries = new CvVersionQueries(harness.versions, harness.storage);

    private CvVersion ready() {
        harness.chat.reply("{\"bulletIds\": [\"b1\", \"b2\", \"b3\"], \"headlineId\": null}");
        CvVersion pending = harness.runner.createPending(Fixtures.USER, Fixtures.posting(), null,
                TailorTrigger.ON_DEMAND);
        return harness.runner.run(pending, Fixtures.profile(), Fixtures.posting());
    }

    private static HttpStatus statusOf(Throwable e) {
        return ((ApiException) e).status();
    }

    @Test
    void anotherUsersVersionDoesNotExistForYou() {
        CvVersion version = ready();
        assertThat(queries.get(Fixtures.USER, version.id())).isEqualTo(version);
        assertThatThrownBy(() -> queries.get(OTHER_USER, version.id()))
                .satisfies(e -> assertThat(statusOf(e)).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> queries.pdf(OTHER_USER, version.id()))
                .satisfies(e -> assertThat(statusOf(e)).isEqualTo(HttpStatus.NOT_FOUND));
        // Internal callers are trusted services and see every version.
        assertThat(queries.getInternal(version.id())).isEqualTo(version);
    }

    @Test
    void thePdfOfAReadyVersionIsServedWithAReadableFilename() throws Exception {
        CvVersion version = ready();
        CvVersionQueries.Pdf pdf = queries.pdf(Fixtures.USER, version.id());
        assertThat(pdf.content().readAllBytes()).startsWith("%PDF".getBytes());
        assertThat(pdf.filename()).isEqualTo("cv-initech-" + version.id() + ".pdf");
        assertThat(queries.pdfInternal(version.id()).version()).isEqualTo(version);
    }

    @Test
    void aPendingVersionHasNoPdfYet() {
        CvVersion pending = harness.runner.createPending(Fixtures.USER, Fixtures.posting(), null, TailorTrigger.AUTO);
        assertThatThrownBy(() -> queries.pdf(Fixtures.USER, pending.id()))
                .satisfies(e -> assertThat(statusOf(e)).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void aReadyVersionWhosePdfIsGoneIs404() {
        CvVersion version = ready();
        harness.storage.objects.clear();
        assertThatThrownBy(() -> queries.pdf(Fixtures.USER, version.id()))
                .satisfies(e -> assertThat(statusOf(e)).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void listsNewestFirstPageByPageFilteredByPosting() {
        for (int i = 0; i < 5; i++) {
            harness.runner.createPending(Fixtures.USER, Fixtures.posting(), null, TailorTrigger.AUTO);
        }
        harness.runner.createPending(OTHER_USER, Fixtures.posting(), null, TailorTrigger.AUTO);

        CursorPage<CvVersion> first = queries.list(Fixtures.USER, Fixtures.POSTING, null, 3);
        CursorPage<CvVersion> second = queries.list(Fixtures.USER, Fixtures.POSTING, first.nextCursor(), 3);

        assertThat(first.items()).hasSize(3);
        assertThat(first.nextCursor()).isNotNull();
        assertThat(second.items()).hasSize(2);
        assertThat(second.nextCursor()).isNull();
        assertThat(first.items().getFirst().id()).isGreaterThan(second.items().getLast().id());
        assertThat(queries.list(Fixtures.USER, Fixtures.id("99"), null, 10).items()).isEmpty();
        assertThat(queries.list(Fixtures.USER, null, null, 10).items()).hasSize(5);
    }

    @Test
    void aCursorThatIsNotOursIs400() {
        assertThatThrownBy(() -> queries.list(Fixtures.USER, null, CursorPage.encode("not-a-uuid"), 10))
                .satisfies(e -> assertThat(statusOf(e)).isEqualTo(HttpStatus.BAD_REQUEST));
    }
}
