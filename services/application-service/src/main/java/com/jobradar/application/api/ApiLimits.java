package com.jobradar.application.api;

/** Request size limits, in one place so validation and the OpenAPI schema agree. */
final class ApiLimits {

    /** A cover note is an email body: generous, but no novels. */
    static final int COVER_NOTE = 5_000;
    /** The user's own notes on an application. */
    static final int NOTES = 4_000;
    static final int STATUS_NOTE = 500;
    /** Same as {@code jobradar.applications.bulk-limit}'s default; the service enforces the configured value. */
    static final int BULK_IDS = 100;
    static final int IDEMPOTENCY_KEY = 200;

    private ApiLimits() {}
}
