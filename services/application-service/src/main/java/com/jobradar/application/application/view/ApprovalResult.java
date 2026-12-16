package com.jobradar.application.application.view;

import java.net.URI;
import java.util.UUID;

/**
 * One item of an approval: the outcome, the application as it is now (null when not found) and why.
 *
 * @param problemType the RFC 9457 problem type when this item was refused (for example
 *                    {@code .../daily-cap-reached}), null when it was approved or unchanged
 */
public record ApprovalResult(UUID id, ApprovalOutcome outcome, ApplicationView application, String detail,
        URI problemType) {

    public ApprovalResult(UUID id, ApprovalOutcome outcome, ApplicationView application, String detail) {
        this(id, outcome, application, detail, null);
    }
}
