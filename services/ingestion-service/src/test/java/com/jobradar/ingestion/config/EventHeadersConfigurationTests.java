package com.jobradar.ingestion.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.EventEnvelope;
import com.jobradar.contracts.events.Freshness;
import com.jobradar.contracts.events.PostingIngested;
import com.jobradar.contracts.events.PostingUpdated;
import com.jobradar.contracts.events.RemotePolicy;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EventHeadersConfigurationTests {

    private static PostingIngested ingested(Freshness freshness) {
        return new PostingIngested(UUID.randomUUID(), "greenhouse", "GitLab", "Backend Engineer", "Remote",
                RemotePolicy.REMOTE, null, Instant.parse("2026-11-10T12:00:00Z"), freshness);
    }

    @Test
    void ingestedPostingsCarryTheirFreshnessAsAHeader() {
        assertThat(EventHeadersConfiguration.headers(ingested(Freshness.HOT)))
                .hasEntrySatisfying("freshness", v -> assertThat(new String((byte[]) v, StandardCharsets.UTF_8)).isEqualTo("hot"));
        assertThat(EventHeadersConfiguration.headers(EventEnvelope.of(ingested(Freshness.BACKLOG), "ingestion-service")))
                .hasEntrySatisfying("freshness", v -> assertThat(new String((byte[]) v, StandardCharsets.UTF_8)).isEqualTo("backlog"));
    }

    @Test
    void otherEventsCarryNoHeaders() {
        assertThat(EventHeadersConfiguration.headers(new PostingUpdated(UUID.randomUUID(), List.of("title")))).isEmpty();
    }
}
