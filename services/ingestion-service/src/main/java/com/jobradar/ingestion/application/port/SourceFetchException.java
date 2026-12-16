package com.jobradar.ingestion.application.port;

/** A source could not be read: no answer, an error status, or a body that is not what was expected. */
public class SourceFetchException extends RuntimeException {

    public SourceFetchException(String message) {
        super(message);
    }

    public SourceFetchException(String message, Throwable cause) {
        super(message, cause);
    }
}
