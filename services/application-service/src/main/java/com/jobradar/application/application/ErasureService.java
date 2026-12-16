package com.jobradar.application.application;

import com.jobradar.application.application.port.ApplicationRepository;
import com.jobradar.application.application.port.CvVersionRegistry;
import com.jobradar.application.application.port.FollowUpRepository;
import com.jobradar.application.application.port.GmailLinkRepository;
import com.jobradar.application.application.port.HistoryRepository;
import com.jobradar.application.application.port.IdempotencyStore;
import com.jobradar.application.application.port.OAuthStateRepository;
import com.jobradar.application.application.port.SendLedger;
import com.jobradar.contracts.events.UserDeleted;
import com.jobradar.starter.events.IdempotentConsumer;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@code user.deleted}: erase every row of the user and revoke their Gmail grant at Google. */
@Service
public class ErasureService {

    private static final Logger log = LoggerFactory.getLogger(ErasureService.class);

    private final ApplicationRepository applications;
    private final HistoryRepository history;
    private final FollowUpRepository followUps;
    private final SendLedger ledger;
    private final GmailLinkRepository links;
    private final OAuthStateRepository states;
    private final CvVersionRegistry cvVersions;
    private final IdempotencyStore idempotencyKeys;
    private final GmailLinkService gmail;
    private final IdempotentConsumer idempotency;

    public ErasureService(ApplicationRepository applications, HistoryRepository history, FollowUpRepository followUps,
            SendLedger ledger, GmailLinkRepository links, OAuthStateRepository states, CvVersionRegistry cvVersions,
            IdempotencyStore idempotencyKeys, GmailLinkService gmail, IdempotentConsumer idempotency) {
        this.applications = applications;
        this.history = history;
        this.followUps = followUps;
        this.ledger = ledger;
        this.links = links;
        this.states = states;
        this.cvVersions = cvVersions;
        this.idempotencyKeys = idempotencyKeys;
        this.gmail = gmail;
        this.idempotency = idempotency;
    }

    @Transactional
    public void onUserDeleted(UUID eventId, UserDeleted event) {
        if (!idempotency.firstDelivery(eventId)) {
            log.debug("Skipping duplicate user.deleted {}", eventId);
            return;
        }
        UUID userId = event.userId();
        // Revoke first, while the encrypted token still exists; a failure must not block the erasure.
        links.findById(userId).ifPresent(gmail::revokeQuietly);
        links.deleteById(userId);
        states.deleteByUserId(userId);
        ledger.deleteByUserId(userId);
        followUps.deleteByUserId(userId);
        history.deleteByUserId(userId);
        applications.deleteByUserId(userId);
        cvVersions.deleteByUserId(userId);
        idempotencyKeys.deleteByUserId(userId);
        log.info("Erased all applications of user {}", userId);
    }
}
