package com.jobradar.agent.api;

import jakarta.validation.constraints.Size;

/** @param mode {@code GENERAL} (default) or {@code CV_BUILDER}; {@code DEFAULT} is accepted as GENERAL */
record CreateConversationRequest(@Size(max = 200) String title, @Size(max = 20) String mode) {}
