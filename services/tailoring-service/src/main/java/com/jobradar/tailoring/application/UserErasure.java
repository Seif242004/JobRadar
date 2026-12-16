package com.jobradar.tailoring.application;

import com.jobradar.tailoring.application.port.AtsReportStore;
import com.jobradar.tailoring.application.port.CvStorage;
import com.jobradar.tailoring.application.port.CvVersionStore;
import com.jobradar.tailoring.application.port.TailorRequestStore;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@code user.deleted}: every row and every PDF of the user goes. Rows first, in one transaction,
 * then the storage prefix; if the storage delete fails the event is redelivered and both steps run
 * again, which is harmless because each is idempotent.
 */
public class UserErasure {

    private static final Logger log = LoggerFactory.getLogger(UserErasure.class);

    private final CvVersionStore versions;
    private final AtsReportStore reports;
    private final TailorRequestStore requests;
    private final CvStorage storage;
    private final TransactionTemplate tx;

    public UserErasure(CvVersionStore versions, AtsReportStore reports, TailorRequestStore requests, CvStorage storage,
            TransactionTemplate tx) {
        this.versions = versions;
        this.reports = reports;
        this.requests = requests;
        this.storage = storage;
        this.tx = tx;
    }

    public void erase(UUID userId) {
        int rows = tx.execute(status -> versions.deleteByUser(userId) + reports.deleteByUser(userId)
                + requests.deleteByUser(userId));
        int files = storage.deletePrefix(CvKeys.userPrefix(userId));
        log.info("Erased user={} rows={} pdfs={}", userId, rows, files);
    }
}
