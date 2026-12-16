package com.jobradar.application.domain.stats;

import java.time.LocalDate;

/** Applications that reached employers in the week starting Monday {@code weekStart}, and how many got an answer. */
public record WeekBucket(LocalDate weekStart, long applications, long responses) {}
