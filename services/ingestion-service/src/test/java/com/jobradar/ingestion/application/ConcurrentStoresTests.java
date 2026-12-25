package com.jobradar.ingestion.application;

import static com.jobradar.ingestion.support.Postings.raw;
import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.ingestion.domain.DeduplicationPolicy;
import com.jobradar.ingestion.domain.TrustScorer;
import com.jobradar.ingestion.domain.TrustWeights;
import com.jobradar.ingestion.support.NoTransactions;
import com.jobradar.ingestion.support.Pipeline;
import com.jobradar.ingestion.support.Postings;
import com.jobradar.ingestion.support.Sources;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

class ConcurrentStoresTests {

    /** Counts how many transactions are open at once, each held for a moment like a real round trip. */
    static final class Counting extends TransactionTemplate {
        final AtomicInteger open = new AtomicInteger();
        final AtomicInteger most = new AtomicInteger();

        Counting() {
            super(NoTransactions.template().getTransactionManager());
        }

        @Override
        public <T> T execute(TransactionCallback<T> action) {
            most.accumulateAndGet(open.incrementAndGet(), Math::max);
            try {
                Thread.sleep(2);
                synchronized (this) {
                    return super.execute(action);
                }
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            } finally {
                open.decrementAndGet();
            }
        }
    }

    @Test
    void sourceRunsStoreInTurnWhenLimited() {
        Counting transactions = new Counting();
        Pipeline p = new Pipeline();
        IngestionService ingestion = new IngestionService(p.postings, p.companies, Postings.preparer(),
                new DeduplicationPolicy(p.rules.dedupeWindow()), new TrustScorer(TrustWeights.defaults()), p.events,
                transactions, p.clock, 1);

        try (var runs = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int board = 0; board < 8; board++) {
                String name = "board" + board;
                runs.submit(() -> ingestion.ingest(Sources.board("greenhouse", name, name), List.of(
                        raw("greenhouse", name + ":1", name, "Backend Engineer", "https://example.com/" + name + "/1"),
                        raw("greenhouse", name + ":2", name, "Data Engineer", "https://example.com/" + name + "/2"))));
            }
        }

        assertThat(transactions.most).hasValue(1);
        assertThat(p.postings.all()).hasSize(16);
    }
}
