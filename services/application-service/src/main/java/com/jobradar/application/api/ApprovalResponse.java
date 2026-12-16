package com.jobradar.application.api;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.jobradar.application.application.view.ApplicationView;
import com.jobradar.application.application.view.ApprovalOutcome;
import com.jobradar.application.application.view.ApprovalResult;

/**
 * {@code POST /applications/{id}/approve}: the application itself (the shape the web app's
 * {@code approve()} parses), plus what the approval did. For apply-assist channels {@code applyUrl} is the
 * link the UI opens so the user applies on the site.
 */
record ApprovalResponse(@JsonUnwrapped ApplicationView application, ApprovalOutcome outcome, String detail) {

    static ApprovalResponse of(ApprovalResult result) {
        return new ApprovalResponse(result.application(), result.outcome(), result.detail());
    }
}
