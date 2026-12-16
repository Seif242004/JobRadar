package com.jobradar.profile.domain;

/**
 * Warnings the no-invention validator attaches to a suggestion. A flag never blocks a suggestion; it
 * tells the user exactly what to double-check, and accepting a flagged suggestion needs an explicit
 * acknowledgement.
 */
public enum SuggestionFlag {
    /** Mentions a technology or skill that appears nowhere in the user's profile. */
    NEW_SKILL,
    /** States a number or percentage the original bullet does not contain. */
    NEW_NUMBER,
    /** Longer than a CV line should be. */
    LONGER_THAN_LIMIT
}
