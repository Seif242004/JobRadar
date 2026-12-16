package com.jobradar.application.application;

import com.jobradar.application.application.port.ApplicationRepository;
import com.jobradar.application.application.port.CvDocuments;
import com.jobradar.application.application.port.DownstreamException;
import com.jobradar.application.application.port.MailDeliveryException;
import com.jobradar.application.application.port.MailSender;
import com.jobradar.application.application.port.ProfileDirectory.ProfileFacts;
import com.jobradar.application.application.port.SendLedger;
import com.jobradar.application.application.port.SendLedger.Claim;
import com.jobradar.application.application.view.ApprovalOutcome;
import com.jobradar.application.domain.Application;
import com.jobradar.application.domain.EmailComposer;
import com.jobradar.application.domain.OutgoingEmail;
import com.jobradar.contracts.events.ApplicationStatus;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Sends the email of an approved application. The order is what makes a double send impossible:
 *
 * <ol>
 *   <li>claim the send ledger row (one atomic statement; a second caller gets IN_FLIGHT or ALREADY_SENT),
 *   <li>send through the configured {@link MailSender}, outside any transaction,
 *   <li>record SENT in the ledger first (committed on its own), then move the application to SENT.
 * </ol>
 *
 * A crash after step 2 leaves the ledger IN_FLIGHT; the scheduler turns that into UNCERTAIN, which is
 * never retried automatically. A crash between the two writes of step 3 is repaired by the scheduler
 * from the ledger. Not transactional itself: each step commits independently on purpose.
 */
@Service
public class SendService {

    private static final Logger log = LoggerFactory.getLogger(SendService.class);

    /** What the user sees about a send; never a token or a stack trace. */
    public record SendResult(ApprovalOutcome outcome, String detail) {}

    private final ApplicationRepository applications;
    private final SendLedger ledger;
    private final CvDocuments cvDocuments;
    private final MailSender mailer;
    private final ApprovalSteps steps;
    private final Clock clock;

    public SendService(ApplicationRepository applications, SendLedger ledger, CvDocuments cvDocuments,
            MailSender mailer, ApprovalSteps steps, Clock clock) {
        this.applications = applications;
        this.ledger = ledger;
        this.cvDocuments = cvDocuments;
        this.mailer = mailer;
        this.steps = steps;
        this.clock = clock;
    }

    public SendResult send(UUID userId, UUID applicationId, Optional<ProfileFacts> profile) {
        Application application = applications.findByIdAndUserId(applicationId, userId)
                .orElseThrow(() -> Problems.applicationNotFound(applicationId));
        // Guardrail: only an application the user approved, and only by email, is ever sent.
        if (application.status() != ApplicationStatus.APPROVED || application.approvedAt() == null
                || !application.isEmail()) {
            return new SendResult(ApprovalOutcome.UNCHANGED, null);
        }
        Claim claim = ledger.claim(applicationId, userId, mailer.name(), clock.instant());
        switch (claim) {
            case ALREADY_SENT -> {
                // The ledger knows it left but the application missed the update: finish it, send nothing.
                steps.completeSent(userId, applicationId, null);
                return new SendResult(ApprovalOutcome.UNCHANGED, "already sent");
            }
            case IN_FLIGHT -> {
                return new SendResult(ApprovalOutcome.UNCHANGED, "the email is being sent right now");
            }
            case UNCERTAIN -> {
                return new SendResult(ApprovalOutcome.SEND_UNCERTAIN, uncertainDetail());
            }
            case CLAIMED -> {
                return deliver(application, profile);
            }
        }
        throw new IllegalStateException("unhandled claim " + claim);
    }

    private SendResult deliver(Application application, Optional<ProfileFacts> profile) {
        UUID userId = application.userId();
        UUID id = application.id();
        byte[] pdf;
        try {
            pdf = cvDocuments.pdf(application.cvVersionId());
        } catch (DownstreamException e) {
            return failed(application, "the tailored CV could not be fetched; nothing was sent, approve again to retry");
        }
        OutgoingEmail email = EmailComposer.compose(application,
                profile.map(ProfileFacts::fullName).orElse(null), profile.map(ProfileFacts::email).orElse(null), pdf);
        String messageId;
        try {
            messageId = mailer.send(userId, email);
        } catch (MailDeliveryException e) {
            return switch (e.kind()) {
                case UNCERTAIN -> uncertain(application, e);
                case NOT_LINKED -> failed(application, "Gmail is not linked or access was revoked; link it again, "
                        + "then approve again. Nothing was sent.");
                case FAILED -> failed(application, "the email provider refused the message; nothing was sent, "
                        + "approve again to retry");
            };
        } catch (RuntimeException e) {
            // An unexpected failure could have happened after the provider accepted the message:
            // treat it as uncertain, never as safe to retry.
            return uncertain(application, e);
        }
        ledger.markSent(id, messageId, clock.instant());
        try {
            steps.completeSent(userId, id, messageId);
        } catch (RuntimeException e) {
            // The email is out and the ledger says so; the scheduler completes the status from the ledger.
            log.error("Application {} was sent but its status could not be updated yet", id, e);
        }
        log.info("Application {} sent for user {} via {}", id, userId, mailer.name());
        return new SendResult(ApprovalOutcome.SENT, null);
    }

    private SendResult failed(Application application, String reason) {
        ledger.markFailed(application.id(), reason, clock.instant());
        steps.recordFailure(application.userId(), application.id(), reason);
        log.warn("Sending application {} failed: {}", application.id(), reason);
        return new SendResult(ApprovalOutcome.SEND_FAILED, reason);
    }

    private SendResult uncertain(Application application, Exception cause) {
        String reason = uncertainDetail();
        ledger.markUncertain(application.id(), reason, clock.instant());
        steps.recordFailure(application.userId(), application.id(), reason);
        log.warn("Sending application {} has an uncertain outcome", application.id(), cause);
        return new SendResult(ApprovalOutcome.SEND_UNCERTAIN, reason);
    }

    private static String uncertainDetail() {
        return "the email provider did not confirm the send in time; check your Sent folder, then mark the "
                + "application SENT or WITHDRAWN. JobRadar will not resend it on its own.";
    }
}
