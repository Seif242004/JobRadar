package com.jobradar.contracts.events;

/** Routing hint set by ingestion: HOT when the posting is younger than two hours. */
public enum Freshness {
    HOT,
    BACKLOG
}
