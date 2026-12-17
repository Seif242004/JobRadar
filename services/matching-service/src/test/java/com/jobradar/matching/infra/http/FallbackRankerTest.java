package com.jobradar.matching.infra.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jobradar.matching.application.port.DownstreamException;
import com.jobradar.matching.application.port.RankerGateway;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class FallbackRankerTest {

    private final RankerGateway remote = mock(RankerGateway.class);
    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-17T20:00:00Z"));
    private final Clock clock = new Clock() {
        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    };
    private final FallbackRanker ranker = new FallbackRanker(remote, clock);
    private final Map<String, Object> features = Map.of("embeddingFit", 0.8, "titleRoleMatch", 1.0);

    @Test
    void usesTheServiceWhenItAnswers() {
        when(remote.score(any(), any(), any())).thenReturn(new RankerGateway.Score("global-v3", 0.7));
        assertThat(ranker.score(UUID.randomUUID(), UUID.randomUUID(), features))
                .isEqualTo(new RankerGateway.Score("global-v3", 0.7));
    }

    @Test
    void leavesTheServiceAloneForAWhileAfterAFailure() {
        when(remote.score(any(), any(), any()))
                .thenThrow(new DownstreamException("ranker-service", "unavailable", "down"));

        assertThatThrownBy(() -> ranker.score(UUID.randomUUID(), UUID.randomUUID(), features))
                .isInstanceOf(DownstreamException.class);
        assertThatThrownBy(() -> ranker.score(UUID.randomUUID(), UUID.randomUUID(), features))
                .isInstanceOfSatisfying(DownstreamException.class,
                        e -> assertThat(e.reason()).isEqualTo(DownstreamException.UNAVAILABLE));
        verify(remote, times(1)).score(any(), any(), any());

        now.set(now.get().plus(FallbackRanker.COOL_DOWN));
        doReturn(new RankerGateway.Score("global-v3", 0.5)).when(remote).score(any(), any(), any());
        assertThat(ranker.score(UUID.randomUUID(), UUID.randomUUID(), features).model()).isEqualTo("global-v3");
        verify(remote, times(2)).score(any(), any(), any());
    }
}
