package com.jobradar.agent.application.port;

/**
 * Another JobRadar service answered with an error or could not be reached. Tools turn it into a failed
 * tool result, so the model can explain or try something else.
 *
 * @see #status() 0 when the service could not be reached
 */
public class DownstreamException extends RuntimeException {

    private final String service;
    private final int status;

    public DownstreamException(String service, int status, String detail) {
        super(detail);
        this.service = service;
        this.status = status;
    }

    public DownstreamException(String service, int status, String detail, Throwable cause) {
        super(detail, cause);
        this.service = service;
        this.status = status;
    }

    public String service() {
        return service;
    }

    public int status() {
        return status;
    }

    public boolean notFound() {
        return status == 404;
    }
}
