package com.jobradar.matching.application;

import com.jobradar.matching.application.port.PostingStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Reads the filter facets of postings stored before they existed, or under older rules, in batches
 * on a background thread at startup. Until a row is done the filters keep it rather than hide it.
 */
@Component
@ConditionalOnProperty(name = "jobradar.matching.facet-backfill.enabled", havingValue = "true", matchIfMissing = true)
class FacetBackfill implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FacetBackfill.class);
    static final int BATCH = 500;

    private final PostingStore postings;

    FacetBackfill(PostingStore postings) {
        this.postings = postings;
    }

    @Override
    public void run(ApplicationArguments args) {
        Thread.ofVirtual().name("facet-backfill").start(this::runNow);
    }

    /** @return how many postings were updated */
    int runNow() {
        int total = 0;
        try {
            for (int done = postings.backfillFacets(BATCH); done > 0; done = postings.backfillFacets(BATCH)) {
                total += done;
            }
            if (total > 0) {
                log.info("Read filter facets for {} stored postings", total);
            }
        } catch (RuntimeException e) {
            // Not fatal: unread rows stay visible under every filter, and the next start tries again.
            log.warn("Facet backfill stopped after {} postings: {}", total, e.toString());
        }
        return total;
    }
}
