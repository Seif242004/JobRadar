package com.jobradar.application.domain;

import static com.jobradar.contracts.events.ApplicationStatus.APPLIED_MANUALLY;
import static com.jobradar.contracts.events.ApplicationStatus.APPROVED;
import static com.jobradar.contracts.events.ApplicationStatus.GHOSTED;
import static com.jobradar.contracts.events.ApplicationStatus.INTERVIEW;
import static com.jobradar.contracts.events.ApplicationStatus.OFFER;
import static com.jobradar.contracts.events.ApplicationStatus.PROPOSED;
import static com.jobradar.contracts.events.ApplicationStatus.REJECTED;
import static com.jobradar.contracts.events.ApplicationStatus.REPLIED;
import static com.jobradar.contracts.events.ApplicationStatus.SENT;
import static com.jobradar.contracts.events.ApplicationStatus.WITHDRAWN;
import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.ApplicationStatus;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Every (from, to) pair of the ten statuses, 100 cases, checked against a table written out by hand
 * from the lifecycle in docs/v2/03-services.md, so a change to the machine must change this table too.
 */
class ApplicationStateMachineTest {

    private static final Set<ApplicationStatus> OUTCOMES = EnumSet.of(REPLIED, INTERVIEW, OFFER, REJECTED, GHOSTED);

    private static final Map<ApplicationStatus, Set<ApplicationStatus>> EXPECTED = Map.of(
            PROPOSED, EnumSet.of(APPROVED, APPLIED_MANUALLY, WITHDRAWN),
            APPROVED, EnumSet.of(SENT, APPLIED_MANUALLY, WITHDRAWN),
            SENT, union(OUTCOMES, WITHDRAWN),
            APPLIED_MANUALLY, union(OUTCOMES, WITHDRAWN),
            REPLIED, EnumSet.of(INTERVIEW, OFFER, REJECTED, WITHDRAWN),
            GHOSTED, EnumSet.of(REPLIED, INTERVIEW, OFFER, REJECTED, WITHDRAWN),
            INTERVIEW, EnumSet.of(OFFER, REJECTED, WITHDRAWN),
            OFFER, EnumSet.noneOf(ApplicationStatus.class),
            REJECTED, EnumSet.noneOf(ApplicationStatus.class),
            WITHDRAWN, EnumSet.noneOf(ApplicationStatus.class));

    static Stream<Arguments> everyPair() {
        List<Arguments> pairs = new ArrayList<>();
        for (ApplicationStatus from : ApplicationStatus.values()) {
            for (ApplicationStatus to : ApplicationStatus.values()) {
                pairs.add(Arguments.of(from, to, EXPECTED.get(from).contains(to)));
            }
        }
        return pairs.stream();
    }

    @ParameterizedTest(name = "{0} -> {1}: {2}")
    @MethodSource("everyPair")
    void allowsExactlyTheDocumentedEdges(ApplicationStatus from, ApplicationStatus to, boolean allowed) {
        assertThat(ApplicationStateMachine.allows(from, to)).isEqualTo(allowed);
    }

    @ParameterizedTest
    @EnumSource(ApplicationStatus.class)
    void nextListsTheSameEdges(ApplicationStatus from) {
        assertThat(ApplicationStateMachine.next(from)).containsExactlyInAnyOrderElementsOf(EXPECTED.get(from));
    }

    @ParameterizedTest
    @EnumSource(ApplicationStatus.class)
    void finalStatusesHaveNoWayOutAndEveryOtherCanBeWithdrawn(ApplicationStatus status) {
        boolean isFinal = status == OFFER || status == REJECTED || status == WITHDRAWN;
        assertThat(ApplicationStateMachine.isFinal(status)).isEqualTo(isFinal);
        assertThat(ApplicationStateMachine.allows(status, WITHDRAWN)).isEqualTo(!isFinal);
        assertThat(ApplicationStateMachine.allows(status, status)).as("never to itself").isFalse();
    }

    @ParameterizedTest
    @EnumSource(ApplicationStatus.class)
    void onlySentAndManualApplicationsAwaitAReply(ApplicationStatus status) {
        assertThat(ApplicationStateMachine.awaitingReply(status)).isEqualTo(status == SENT || status == APPLIED_MANUALLY);
        assertThat(ApplicationStateMachine.isResponse(status))
                .isEqualTo(status == REPLIED || status == INTERVIEW || status == OFFER || status == REJECTED);
    }

    @ParameterizedTest
    @EnumSource(ApplicationStatus.class)
    void nothingButApprovalLeadsToSent(ApplicationStatus from) {
        // Guardrail: an email can only be sent from APPROVED, so every send traces back to an approval.
        assertThat(ApplicationStateMachine.allows(from, SENT)).isEqualTo(from == APPROVED);
        assertThat(ApplicationStateMachine.allows(from, APPROVED)).isEqualTo(from == PROPOSED);
    }

    private static Set<ApplicationStatus> union(Set<ApplicationStatus> set, ApplicationStatus extra) {
        EnumSet<ApplicationStatus> copy = EnumSet.copyOf(set);
        copy.add(extra);
        return copy;
    }
}
