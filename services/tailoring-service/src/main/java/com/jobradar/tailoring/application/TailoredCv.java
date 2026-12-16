package com.jobradar.tailoring.application;

import com.jobradar.tailoring.domain.SelectionMethod;
import com.jobradar.tailoring.domain.ats.AtsResult;
import java.util.List;
import java.util.UUID;

/**
 * The outcome of one pipeline run, before it is stored.
 *
 * @param bulletIds      the bullets on the page, in rank order
 * @param droppedBullets ranked bullets the page-fit loop left out
 * @param fallbackReason why the deterministic selector was used, or null when the LLM's choice was used
 */
public record TailoredCv(UUID baseCvId, List<UUID> bulletIds, String headline, AtsResult ats, String pdfKey,
        int pageCount, String renderer, SelectionMethod method, String model, int droppedBullets,
        String fallbackReason) {

    public TailoredCv {
        bulletIds = List.copyOf(bulletIds);
    }
}
