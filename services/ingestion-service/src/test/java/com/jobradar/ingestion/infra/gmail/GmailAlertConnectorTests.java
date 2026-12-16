package com.jobradar.ingestion.infra.gmail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.contracts.events.ApplyChannel;
import com.jobradar.ingestion.application.port.SourceFetchException;
import com.jobradar.ingestion.application.port.SourceRateLimitedException;
import com.jobradar.ingestion.domain.RawPosting;
import com.jobradar.ingestion.domain.SourceDefinition;
import com.jobradar.ingestion.support.Sources;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Ported from v1. v2 reads one mailbox configured from the environment instead of one per user. */
class GmailAlertConnectorTests {

    private static final GmailSettings SETTINGS =
            new GmailSettings("client-id", "client-secret", "RT", "JobRadar", 3, 50, "http://unused", "http://unused");
    private static final SourceDefinition SOURCE = Sources.of("gmail:alerts", "gmail", Map.of());

    /** In-memory Gmail: a label and the messages in it. Records every call. */
    private static final class FakeGmail implements GmailApi {
        String labelId = "Label_7";
        final Map<String, List<String>> idsByLabel = new HashMap<>();
        final Map<String, byte[]> messages = new HashMap<>();
        final List<String> calls = new ArrayList<>();
        boolean revoked;
        RuntimeException failOnList;

        @Override
        public String accessToken(String refreshToken) {
            calls.add("token");
            if (revoked) {
                throw new GmailAccessException("Google rejected the refresh token");
            }
            return "access-for-" + refreshToken;
        }

        @Override
        public Optional<String> labelId(String accessToken, String labelName) {
            calls.add("label:" + labelName);
            return Optional.ofNullable(labelId);
        }

        @Override
        public List<String> messageIds(String accessToken, String labelId, int newerThanDays, int max) {
            calls.add("list:" + labelId + ":" + newerThanDays + ":" + max);
            if (failOnList != null) {
                throw failOnList;
            }
            return idsByLabel.getOrDefault(labelId, List.of());
        }

        @Override
        public RawMessage message(String accessToken, String messageId) {
            calls.add("get:" + messageId);
            return new RawMessage(messages.get(messageId), Emails.RECEIVED);
        }
    }

    private final FakeGmail gmail = new FakeGmail();

    private GmailAlertConnector connector(GmailSettings settings) {
        return new GmailAlertConnector(gmail, new AlertParsers(), settings);
    }

    private void givenMail(String... emails) {
        List<String> ids = new ArrayList<>();
        for (String email : emails) {
            ids.add(email);
            gmail.messages.put(email, Emails.bytes(email));
        }
        gmail.idsByLabel.put(gmail.labelId, ids);
    }

    @Test
    void readsOnlyTheConfiguredLabelAndTurnsItsAlertsIntoPostings() {
        givenMail("linkedin-alert.eml", "wuzzuf-alert.eml", "bayt-alert.eml");

        List<RawPosting> postings = connector(SETTINGS).fetch(SOURCE);

        assertThat(postings).hasSize(9);
        assertThat(postings).allSatisfy(p -> {
            assertThat(p.source()).isEqualTo("gmail");
            assertThat(p.channelHint()).isEqualTo(ApplyChannel.WEB);
        });
        // The only calls: token, label lookup by the configured name, a list filtered by that label, and one get per message.
        assertThat(gmail.calls).containsExactly(
                "token", "label:JobRadar", "list:Label_7:3:50",
                "get:linkedin-alert.eml", "get:wuzzuf-alert.eml", "get:bayt-alert.eml");
    }

    @Test
    void theSourceMayNameAnotherLabel() {
        givenMail("bayt-alert.eml");

        connector(SETTINGS).fetch(Sources.of("gmail:other", "gmail", Map.of("label", "Jobs/Alerts")));

        assertThat(gmail.calls).contains("label:Jobs/Alerts");
    }

    @Test
    void aMessageIsReadOnceNotOnEveryPoll() {
        givenMail("linkedin-alert.eml");
        GmailAlertConnector connector = connector(SETTINGS);

        assertThat(connector.fetch(SOURCE)).hasSize(3);
        gmail.calls.clear();
        assertThat(connector.fetch(SOURCE)).isEmpty();

        assertThat(gmail.calls).noneMatch(call -> call.startsWith("get:"));
    }

    @Test
    void aMessageWithNoRecognisedJobsIsStillRememberedSoItIsNotFetchedForever() {
        givenMail("newsletter-no-jobs.eml");
        GmailAlertConnector connector = connector(SETTINGS);

        assertThat(connector.fetch(SOURCE)).isEmpty();
        gmail.calls.clear();
        connector.fetch(SOURCE);

        assertThat(gmail.calls).noneMatch(call -> call.startsWith("get:"));
    }

    @Test
    void aRevokedTokenOrAMissingLabelFailsTheRunWithAReadableReason() {
        gmail.revoked = true;
        assertThatThrownBy(() -> connector(SETTINGS).fetch(SOURCE))
                .isInstanceOf(SourceFetchException.class)
                .hasMessageContaining("refresh token");

        gmail.revoked = false;
        gmail.labelId = null;
        assertThatThrownBy(() -> connector(SETTINGS).fetch(SOURCE))
                .isInstanceOf(SourceFetchException.class)
                .hasMessageContaining("no label named 'JobRadar'");
    }

    @Test
    void aRateLimitFromGoogleStopsTheRun() {
        givenMail("bayt-alert.eml");
        gmail.failOnList = new SourceRateLimitedException("gmail", Duration.ofMinutes(10));

        assertThatThrownBy(() -> connector(SETTINGS).fetch(SOURCE)).isInstanceOf(SourceRateLimitedException.class);
    }

    @Test
    void withoutCredentialsItIsNotConfiguredAndCallsNothing() {
        givenMail("bayt-alert.eml");
        GmailAlertConnector connector =
                connector(new GmailSettings("", "", "", "JobRadar", 3, 50, "http://unused", "http://unused"));

        assertThat(connector.configured()).isFalse();
        assertThat(connector.fetch(SOURCE)).isEmpty();
        assertThat(gmail.calls).isEmpty();
    }

    @Test
    void settingsNeverPrintTheSecrets() {
        assertThat(SETTINGS.toString()).doesNotContain("client-secret", "RT").contains("configured=true");
    }
}
