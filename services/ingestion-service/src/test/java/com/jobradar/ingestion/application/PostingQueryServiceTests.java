package com.jobradar.ingestion.application;

import static com.jobradar.ingestion.support.Postings.raw;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.ingestion.domain.Posting;
import com.jobradar.ingestion.support.Pipeline;
import com.jobradar.starter.web.ApiException;
import com.jobradar.starter.web.CursorPage;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class PostingQueryServiceTests {

    private final Pipeline p = new Pipeline();
    private final PostingQueryService service = new PostingQueryService(p.postings, p.clock);

    private List<UUID> ingest(int count) {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            ids.add(p.ingestion.ingestOne(null, raw("greenhouse", "acme:" + i, "Acme", "Engineer " + i,
                    "https://acme.com/jobs/" + i), null, false).postingId());
            p.clock.advance(Duration.ofMinutes(1));
        }
        return ids;
    }

    @Test
    void anUnknownPostingIsNotFound() {
        assertThatThrownBy(() -> service.get(UUID.randomUUID()))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void aJobPageIsReadOnceForEveryoneWhoOpensItWithinFiveMinutes() {
        UUID id = ingest(1).get(0);
        Posting first = service.page(id);
        p.clock.advance(Duration.ofMinutes(4));
        assertThat(service.page(id)).isSameAs(first);

        p.clock.advance(Duration.ofMinutes(1));
        assertThat(service.page(id)).isNotNull();
        assertThatThrownBy(() -> service.page(UUID.randomUUID())).isInstanceOf(ApiException.class);
    }

    @Test
    void aBatchKeepsTheAskedOrderAndSkipsUnknownIds() {
        List<UUID> ids = ingest(3);
        List<UUID> asked = List.of(ids.get(2), UUID.randomUUID(), ids.get(0), ids.get(2));

        assertThat(service.batch(asked)).extracting(Posting::id).containsExactly(ids.get(2), ids.get(0));
    }

    @Test
    void aBatchIsCapped() {
        List<UUID> tooMany = IntStream.range(0, PostingQueryService.MAX_BATCH + 1).mapToObj(i -> UUID.randomUUID()).toList();

        assertThatThrownBy(() -> service.batch(tooMany))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void searchPagesNewestFirstWithACursor() {
        List<UUID> ids = ingest(5);
        List<UUID> newestFirst = new ArrayList<>(ids);
        Collections.reverse(newestFirst);

        CursorPage<Posting> first = service.search(PostingFilter.NONE, null, 2);
        CursorPage<Posting> second = service.search(PostingFilter.NONE, first.nextCursor(), 2);
        CursorPage<Posting> third = service.search(PostingFilter.NONE, second.nextCursor(), 2);

        assertThat(first.items()).extracting(Posting::id).containsExactlyElementsOf(newestFirst.subList(0, 2));
        assertThat(second.items()).extracting(Posting::id).containsExactlyElementsOf(newestFirst.subList(2, 4));
        assertThat(third.items()).extracting(Posting::id).containsExactly(newestFirst.get(4));
        assertThat(third.nextCursor()).isNull();
    }

    @Test
    void badCursorsAndFiltersAreRejected() {
        assertThatThrownBy(() -> service.search(PostingFilter.NONE, CursorPage.encode("yesterday|x"), 10))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> service.search(new PostingFilter(null, null, null, null, null, 1.5, false), null, 10))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST));
    }
}
