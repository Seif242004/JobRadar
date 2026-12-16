package com.jobradar.notification.application;

import com.jobradar.notification.application.port.PendingBatchStore;
import com.jobradar.notification.application.port.PendingBatchStore.PendingItem;
import com.jobradar.notification.application.port.PostingLookup;
import com.jobradar.notification.domain.NotificationTexts;
import com.jobradar.notification.domain.NotificationTexts.BatchItem;
import com.jobradar.notification.domain.PostingInfo;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Every three hours, one message per user listing the warm matches collected since the last batch.
 * One interruption for many good-but-not-urgent postings instead of one each.
 */
@Service
public class WarmBatchService {

    private static final Logger log = LoggerFactory.getLogger(WarmBatchService.class);

    private final PendingBatchStore batches;
    private final PostingLookup postings;
    private final Notifier notifier;
    private final TransactionOperations transactions;
    private final Clock clock;

    public WarmBatchService(PendingBatchStore batches, PostingLookup postings, Notifier notifier,
            TransactionOperations transactions, Clock clock) {
        this.batches = batches;
        this.postings = postings;
        this.notifier = notifier;
        this.transactions = transactions;
        this.clock = clock;
    }

    /** @return the number of users who got a batch */
    public int run() {
        Instant now = clock.instant();
        // The run's hour identifies the batch, so a run retried within the hour cannot notify twice.
        String batchKey = now.truncatedTo(ChronoUnit.HOURS).toString();
        int sent = 0;
        for (UUID userId : batches.usersWithPending()) {
            try {
                Boolean notified = transactions.execute(status -> batchFor(userId, now, batchKey));
                if (Boolean.TRUE.equals(notified)) {
                    sent++;
                }
            } catch (RuntimeException e) {
                log.warn("Warm batch for user {} failed", userId, e);
            }
        }
        return sent;
    }

    private boolean batchFor(UUID userId, Instant now, String batchKey) {
        List<PendingItem> items = batches.claim(userId, now);
        if (items.isEmpty()) {
            return false;
        }
        Map<UUID, PostingInfo> infos = postings.findAll(items.stream().map(PendingItem::postingId).toList());
        List<BatchItem> lines = items.stream()
                .map(i -> new BatchItem(i.postingId(), infos.get(i.postingId()), i.fitScore()))
                .toList();
        return notifier.notify(userId, NotificationTexts.warmBatch(lines, batchKey)).isPresent();
    }
}
