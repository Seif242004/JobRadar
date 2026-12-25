package com.jobradar.matching.application;

import static com.jobradar.matching.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jobradar.contracts.events.FeedbackKind;
import com.jobradar.contracts.events.FeedbackRecorded;
import com.jobradar.matching.Fixtures;
import com.jobradar.matching.application.port.FeedbackStore;
import com.jobradar.matching.application.port.MatchStore;
import com.jobradar.matching.application.port.MatchStore.StoredMatch;
import com.jobradar.starter.web.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

class FeedbackServiceTest {

    private final MatchStore matches = mock(MatchStore.class);
    private final MatchLookup lookup = mock(MatchLookup.class);
    private final FeedbackStore feedback = mock(FeedbackStore.class);
    private final List<Object> published = new ArrayList<>();
    private final FeedbackService service = new FeedbackService(matches, lookup, feedback, published::add,
            Clock.fixed(NOW, ZoneOffset.UTC));
    private final UUID userId = UUID.randomUUID();

    @Test
    void feedbackKeepsTheFeaturesTheUserWasShownAndIsPublished() {
        var posting = Fixtures.internship(Duration.ofHours(1));
        Map<String, Object> features = Map.of("embeddingFit", 0.82, "ageHours", 1.0);
        var record = new MatchRecord(userId, posting.id(), true, null, 82.0, null, null, null, 82.0, features,
                null, null, List.of(), 1.0, "HOT", NOW, null, null);
        when(matches.find(userId, posting.id())).thenReturn(Optional.of(new StoredMatch(record, posting)));

        var receipt = service.record(userId, posting.id(), FeedbackKind.APPLIED);

        var entry = ArgumentCaptor.forClass(FeedbackStore.Entry.class);
        verify(feedback).save(entry.capture());
        assertThat(entry.getValue().features()).isEqualTo(features);
        assertThat(entry.getValue().fitScore()).isEqualTo(82.0);
        verify(matches).setFeedback(userId, posting.id(), FeedbackKind.APPLIED);
        assertThat(published).containsExactly(new FeedbackRecorded(userId, posting.id(), FeedbackKind.APPLIED, 82.0));
        assertThat(receipt.createdAt()).isEqualTo(NOW);
        assertThat(receipt.id()).isEqualTo(entry.getValue().id());
    }

    @Test
    void feedbackOnAPostingTheFiltersTurnedDownStoresItFirst() {
        var posting = Fixtures.posting("Backend Intern", "Lisbon", "ONSITE", null);
        var verdict = new StoredMatch(MatchScorer.ineligible(userId, posting, "Outside Egypt and not remote", NOW), posting);
        when(lookup.find(userId, posting.id())).thenReturn(Optional.of(verdict));

        service.record(userId, posting.id(), FeedbackKind.SAVED);

        var order = org.mockito.Mockito.inOrder(matches);
        order.verify(matches).upsert(verdict.match());
        order.verify(matches).setFeedback(userId, posting.id(), FeedbackKind.SAVED);
    }

    @Test
    void feedbackOnAnUnknownMatchIsNotFound() {
        assertThatThrownBy(() -> service.record(userId, UUID.randomUUID(), FeedbackKind.SAVED))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void clearingTakesBackTheLastActionWithoutPublishing() {
        var posting = Fixtures.internship(Duration.ofHours(1));
        var record = new MatchRecord(userId, posting.id(), true, null, 82.0, null, null, null, 82.0, Map.of(),
                null, null, List.of(), 1.0, "HOT", NOW, null, null);
        when(matches.find(userId, posting.id())).thenReturn(Optional.of(new StoredMatch(record, posting)));

        service.clear(userId, posting.id());

        verify(matches).clearFeedback(userId, posting.id());
        assertThat(published).isEmpty();
    }

    @Test
    void clearingAnUnknownMatchIsNotFound() {
        assertThatThrownBy(() -> service.clear(userId, UUID.randomUUID()))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND));
    }
}
