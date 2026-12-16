package com.jobradar.ingestion.application.port;

/** A pasted job URL could not be turned into a posting. */
public class PageReadException extends RuntimeException {

    /** Why, so the API can answer with the right problem type. */
    public enum Reason {
        /** A job board that forbids automated access (LinkedIn, Wuzzuf…): paste the text instead. */
        BLOCKED_HOST,
        /** robots.txt disallows the page for our user agent. */
        ROBOTS_DISALLOWED,
        /** No answer, or an error status. */
        UNREACHABLE,
        /** The page holds nothing that reads as a job posting. */
        UNREADABLE
    }

    private final Reason reason;

    public PageReadException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
