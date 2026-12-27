package com.jobradar.application.application;

import com.jobradar.application.domain.IllegalTransitionException;
import com.jobradar.starter.web.ApiException;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/** The problem types this service answers with, so slugs and wording stay in one place. */
public final class Problems {

    public static final String DAILY_CAP_REACHED = "daily-cap-reached";

    private Problems() {}

    public static ApiException applicationNotFound(UUID id) {
        return ApiException.notFound("Application", id);
    }

    public static ApiException postingNotFound(UUID id) {
        return ApiException.notFound("Posting", id);
    }


    public static ApiException dailyCapReached(int cap, long used, Instant resetsAt) {
        return new DailyCapReachedException(cap, used, resetsAt);
    }

    public static String dailyCapDetail(int cap, long used, Instant resetsAt) {
        return "You have approved " + used + " of " + cap + " applications that send today; the cap resets at "
                + resetsAt + ".";
    }

    public static ApiException illegalTransition(IllegalTransitionException e) {
        return ApiException.conflict("invalid-transition", "Status change not allowed", e.getMessage());
    }

    public static ApiException alreadyProposed(UUID existingId) {
        return ApiException.conflict("already-proposed", "Already in your review queue",
                "this posting already has a proposal waiting for your approval (" + existingId + ")");
    }

    public static ApiException applicationExists(UUID existingId) {
        return ApiException.conflict("application-exists", "Application exists",
                "you already have an application for this posting (" + existingId + ")");
    }

    public static ApiException noEmailTarget() {
        return ApiException.badRequest("no-email-target", "No email address",
                "this posting has no email address to apply to; open its apply link instead");
    }

    public static ApiException unknownCvVersion(UUID cvVersionId) {
        return ApiException.badRequest("unknown-cv-version", "Unknown CV version",
                "CV version " + cvVersionId + " was not tailored for you");
    }

    public static ApiException cvRequired() {
        return ApiException.conflict("cv-required", "Tailored CV required",
                "an email application needs a tailored CV attached; tailor one for this posting first");
    }

    public static ApiException notEditable() {
        return ApiException.conflict("not-editable", "Not editable",
                "the cover note can only change while the application waits for approval");
    }

    public static ApiException noDateToCorrect() {
        return ApiException.conflict("no-date-to-correct", "This date cannot be changed",
                "only the day of an application you sent yourself can be corrected");
    }

    public static ApiException badAppliedDate() {
        return ApiException.badRequest("invalid-date", "Invalid date", "pick a day in the last year, today included");
    }

    public static ApiException nothingToUndo() {
        return ApiException.conflict("nothing-to-undo", "Nothing to take back",
                "only the last change you made yourself can be taken back; an approval or a sent email cannot");
    }

    public static ApiException gmailNotLinked() {
        return ApiException.conflict("gmail-not-linked", "Gmail not linked",
                "link your Gmail account in Settings before approving email applications; nothing was sent");
    }

    public static ApiException gmailNotConfigured() {
        return ApiException.unavailable("gmail-not-configured", "Gmail sending is not configured",
                "this JobRadar instance has no Google OAuth client or token encryption key configured; "
                        + "email applications cannot be sent from Gmail");
    }

    public static ApiException senderNotConfigured(String sender) {
        return ApiException.unavailable("sender-not-configured", "Email sending is not configured",
                "the " + sender + " sender is missing configuration; nothing was sent");
    }

    public static ApiException useApproveEndpoint() {
        return ApiException.badRequest("use-approve", "Approve through the review queue",
                "approval goes through POST /applications/{id}/approve, which enforces the daily cap");
    }

    public static ApiException onlySystemSends() {
        return ApiException.badRequest("system-status", "Set by the system",
                "SENT is set when the email leaves; you can only confirm it after an uncertain send");
    }

    public static ApiException tooEarlyToGhost(Instant from) {
        return ApiException.conflict("too-early-to-ghost", "Too early to call it ghosted",
                "an application counts as ghosted only without a reply for a while; you can mark it from " + from);
    }

    public static ApiException sendInProgress() {
        return ApiException.conflict("send-in-progress", "Email is being sent",
                "this application's email is being sent or may already have been sent; check your Sent folder");
    }

    public static ApiException downstream(String service) {
        return ApiException.unavailable("downstream-unavailable", "A service is unavailable",
                service + " could not answer; try again in a moment");
    }

    public static ApiException idempotencyMismatch() {
        return ApiException.conflict("idempotency-key-reused", "Idempotency key reused",
                "this Idempotency-Key was already used for a different request");
    }

    public static ApiException idempotencyInProgress() {
        return new ApiException(HttpStatus.CONFLICT, "request-in-progress", "Request in progress",
                "the first request with this Idempotency-Key is still running");
    }

    public static ApiException tooMany(int limit) {
        return ApiException.badRequest("too-many-ids", "Too many applications",
                "approve at most " + limit + " applications at once");
    }
}
