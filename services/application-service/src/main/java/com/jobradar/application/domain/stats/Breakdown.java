package com.jobradar.application.domain.stats;

/** Outcomes of the applications that share one key (a source, a CV version). */
public record Breakdown(String key, long sent, long responses, long interviewsWithinWindow, double responseRate) {}
