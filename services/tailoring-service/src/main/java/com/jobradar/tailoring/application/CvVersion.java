package com.jobradar.tailoring.application;

import com.jobradar.tailoring.domain.CvVersionStatus;
import com.jobradar.tailoring.domain.Posting;
import com.jobradar.tailoring.domain.SelectionMethod;
import com.jobradar.tailoring.domain.TailorTrigger;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One tailored CV for one posting: which of the user's bullets it shows, how it scores, and where
 * its PDF is. A user can have several versions for one posting (one per on-demand request).
 *
 * @param pdfKey storage key {@code cv/<userId>/<id>.pdf}; null until READY
 */
public record CvVersion(
        UUID id,
        UUID userId,
        UUID postingId,
        UUID baseCvId,
        List<UUID> bulletIds,
        String headline,
        Double atsScore,
        List<String> matchedKeywords,
        List<String> missingKeywords,
        String pdfKey,
        Integer pageCount,
        String renderer,
        CvVersionStatus status,
        String error,
        SelectionMethod selectionMethod,
        String model,
        TailorTrigger trigger,
        String postingTitle,
        String companyName,
        Instant createdAt,
        Instant updatedAt) {

    public CvVersion {
        bulletIds = bulletIds == null ? List.of() : List.copyOf(bulletIds);
        matchedKeywords = matchedKeywords == null ? List.of() : List.copyOf(matchedKeywords);
        missingKeywords = missingKeywords == null ? List.of() : List.copyOf(missingKeywords);
    }

    public static CvVersion pending(UUID id, UUID userId, Posting posting, UUID baseCvId, TailorTrigger trigger,
            Instant now) {
        return new CvVersion(id, userId, posting.id(), baseCvId, List.of(), null, null, List.of(), List.of(), null, null,
                null, CvVersionStatus.PENDING, null, null, null, trigger, posting.title(), posting.companyName(), now, now);
    }

    public boolean ready() {
        return status == CvVersionStatus.READY && pdfKey != null;
    }

    public boolean ownedBy(UUID user) {
        return userId.equals(user);
    }
}
