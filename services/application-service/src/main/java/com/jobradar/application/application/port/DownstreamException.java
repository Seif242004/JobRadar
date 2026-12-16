package com.jobradar.application.application.port;

/** Another service could not answer (down, timed out, or an unexpected status). */
public class DownstreamException extends RuntimeException {

    private final String service;

    public DownstreamException(String service, String message, Throwable cause) {
        super(service + ": " + message, cause);
        this.service = service;
    }

    public String service() {
        return service;
    }
}
