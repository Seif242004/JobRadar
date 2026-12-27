package com.jobradar.matching.application.port;

/** The order of a match list. */
public enum MatchSort {
    /** By priority: how well it fits and how fresh it is. */
    BEST,
    /** The newest posting first. */
    NEWEST,
    /** The nearest deadline first; only postings with a deadline still ahead. */
    CLOSING
}
