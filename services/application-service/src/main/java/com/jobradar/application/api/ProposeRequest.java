package com.jobradar.application.api;

import com.jobradar.application.application.ProposalCommand;
import com.jobradar.contracts.events.ApplyChannel;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * {@code POST /applications}. Every field but the posting is optional: the CV defaults to the latest
 * one tailored for the posting, the channel to the posting's own.
 */
record ProposeRequest(@NotNull UUID postingId, UUID cvVersionId, ApplyChannel channel,
        @Size(max = ApiLimits.COVER_NOTE) String coverNote) {

    ProposalCommand toCommand() {
        return new ProposalCommand(postingId, cvVersionId, channel, coverNote);
    }
}
