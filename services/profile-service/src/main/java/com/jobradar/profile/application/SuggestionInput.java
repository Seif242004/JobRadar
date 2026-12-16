package com.jobradar.profile.application;

import com.jobradar.profile.domain.BulletSection;
import java.util.UUID;

/**
 * One suggestion from the agent.
 *
 * @param bulletId the bullet to rewrite, or null to propose a new bullet
 * @param section  required for a new bullet; ignored for a rewrite
 * @param group    the heading a new bullet goes under
 */
public record SuggestionInput(UUID bulletId, BulletSection section, String group, String proposedText,
        String rationale) {}
