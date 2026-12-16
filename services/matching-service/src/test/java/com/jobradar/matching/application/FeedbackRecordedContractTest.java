package com.jobradar.matching.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.EventEnvelope;
import com.jobradar.contracts.events.FeedbackKind;
import com.jobradar.contracts.events.FeedbackRecorded;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.json.JsonMapper;

/**
 * Pins the {@code feedback.recorded} message on {@code jobradar.feedback.v1}, envelope included, to
 * {@code contracts/feedback-recorded.json}. The ranker (Python) parses the same file in its tests.
 */
class FeedbackRecordedContractTest {

    @Test
    void theFeedbackEventOnTheWireMatchesTheContractFixture() throws Exception {
        var event = new FeedbackRecorded(UUID.fromString("0193e0a0-0000-7000-8000-000000000001"),
                UUID.fromString("0190a5b2-0000-7000-8000-0000000000aa"), FeedbackKind.APPLIED, 83.33);
        var envelope = new EventEnvelope<>(UUID.fromString("0193e0a0-0000-7000-8000-0000000000f1"), event.type(),
                event.version(), Instant.parse("2026-12-16T10:00:00Z"), "matching-service", event.key(), event);

        String wire = JsonMapper.builder().build().writeValueAsString(envelope);

        JSONAssert.assertEquals(new ClassPathResource("contracts/feedback-recorded.json")
                .getContentAsString(StandardCharsets.UTF_8), wire, JSONCompareMode.STRICT);
        assertThat(event.topic()).isEqualTo("jobradar.feedback.v1");
    }
}
