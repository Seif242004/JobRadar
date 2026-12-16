package com.jobradar.profile.application.view;

import java.util.List;
import java.util.UUID;

/** @param trackId the track that uses this base CV, if any */
public record BaseCvView(UUID id, String name, UUID trackId, List<UUID> bulletIds) {}
