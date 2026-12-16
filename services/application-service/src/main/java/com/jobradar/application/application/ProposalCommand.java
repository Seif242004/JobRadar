package com.jobradar.application.application;

import com.jobradar.contracts.events.ApplyChannel;
import java.util.UUID;

/** {@code POST /applications}: what to apply to and, optionally, with which CV, channel and note. */
public record ProposalCommand(UUID postingId, UUID cvVersionId, ApplyChannel channel, String coverNote) {}
