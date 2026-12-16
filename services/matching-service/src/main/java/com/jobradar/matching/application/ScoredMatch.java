package com.jobradar.matching.application;

import com.jobradar.contracts.events.Band;

/** What scoring stored, with the band and priority at scoring time. */
public record ScoredMatch(MatchRecord record, Band band, double priority) {}
