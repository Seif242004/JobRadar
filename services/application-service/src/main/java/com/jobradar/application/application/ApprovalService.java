package com.jobradar.application.application;

import com.jobradar.application.application.ApprovalSteps.Step;
import com.jobradar.application.application.SendService.SendResult;
import com.jobradar.application.application.port.ApplicationRepository;
import com.jobradar.application.application.port.MailSender;
import com.jobradar.application.application.port.ProfileDirectory;
import com.jobradar.application.application.port.SendLedger;
import com.jobradar.application.application.view.ApplicationView;
import com.jobradar.application.application.view.ApprovalOutcome;
import com.jobradar.application.application.view.ApprovalResult;
import com.jobradar.application.application.view.BulkApprovalView;
import com.jobradar.application.domain.Application;
import com.jobradar.application.domain.DailyCap;
import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.starter.web.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The only path to sending anything (guardrail: nothing leaves without the user's explicit approval).
 * Approval runs only on the user's own request to {@code POST /applications/{id}/approve} or the bulk
 * endpoint; there is no scheduled, event-driven or agent path into this class.
 *
 * <p>EMAIL applications are approved and then sent from the user's account; every other channel is only
 * approved, and the response carries the apply link so the user applies on the site themselves.
 */
@Service
public class ApprovalService {

    private final ApplicationRepository applications;
    private final ApprovalSteps steps;
    private final SendService sends;
    private final SendLedger ledger;
    private final MailSender mailer;
    private final ProfileDirectory profiles;
    private final ApplicationSettings settings;
    private final Clock clock;

    public ApprovalService(ApplicationRepository applications, ApprovalSteps steps, SendService sends,
            SendLedger ledger, MailSender mailer, ProfileDirectory profiles, ApplicationSettings settings,
            Clock clock) {
        this.applications = applications;
        this.steps = steps;
        this.sends = sends;
        this.ledger = ledger;
        this.mailer = mailer;
        this.profiles = profiles;
        this.settings = settings;
        this.clock = clock;
    }

    /**
     * Approves one application. Problems (not found, cap reached, Gmail not linked, not approvable) are
     * thrown as {@link ApiException}s; a failed or uncertain send is reported in the result, because the
     * approval itself stands.
     */
    public ApprovalResult approve(UUID userId, UUID applicationId) {
        return approveOne(new ApprovalContext(userId, profiles, settings), applicationId);
    }

    /**
     * Approves several applications in request order, each in its own short transaction, so one failure
     * never undoes the others. Every id gets its own result. Once the daily cap is reached, the remaining
     * email applications get {@code CAP_REACHED} (they stay PROPOSED) while apply-assist ones, which send
     * nothing and are not capped, are still approved.
     */
    public BulkApprovalView approveAll(UUID userId, List<UUID> ids) {
        List<UUID> unique = List.copyOf(new LinkedHashSet<>(ids));
        if (unique.size() > settings.bulkLimit()) {
            throw Problems.tooMany(settings.bulkLimit());
        }
        ApprovalContext context = new ApprovalContext(userId, profiles, settings);
        List<ApprovalResult> results = new ArrayList<>();
        List<UUID> approved = new ArrayList<>();
        boolean capReached = false;
        for (UUID id : unique) {
            try {
                ApprovalResult result = approveOne(context, id);
                results.add(result);
                if (result.outcome() != ApprovalOutcome.UNCHANGED) {
                    approved.add(id);
                }
            } catch (DailyCapReachedException e) {
                results.add(new ApprovalResult(id, ApprovalOutcome.CAP_REACHED, view(userId, id), e.getMessage(),
                        e.type()));
                capReached = true;
            } catch (ApiException e) {
                results.add(new ApprovalResult(id, outcomeOf(e), view(userId, id), e.getMessage(), e.type()));
            }
        }
        Instant now = clock.instant();
        DailyCap cap = capOrDefault(context);
        long usedToday = applications.countEmailApprovalsSince(userId, cap.dayStart(now));
        return new BulkApprovalView(results, approved, capReached, cap.limit(), usedToday, cap.nextReset(now));
    }

    private ApprovalResult approveOne(ApprovalContext context, UUID id) {
        UUID userId = context.userId();
        Application application = applications.findByIdAndUserId(id, userId)
                .orElseThrow(() -> Problems.applicationNotFound(id));
        boolean sends = application.isEmail()
                && (application.status() == ApplicationStatus.PROPOSED || application.status() == ApplicationStatus.APPROVED);
        DailyCap cap = null;
        if (sends) {
            // Checked before approving, so an approval never stands that could not send.
            requireSendable(application);
            cap = context.cap();
        }
        Step step = steps.approve(userId, id, cap);
        if (!sends) {
            return result(userId, id, step == Step.APPROVED ? ApprovalOutcome.APPROVED : ApprovalOutcome.UNCHANGED, null);
        }
        SendResult sent = this.sends.send(userId, id, context.profile());
        ApprovalOutcome outcome = sent.outcome() == ApprovalOutcome.UNCHANGED && step == Step.APPROVED
                ? ApprovalOutcome.APPROVED : sent.outcome();
        return result(userId, id, outcome, sent.detail());
    }

    private void requireSendable(Application application) {
        if (application.cvVersionId() == null) {
            throw Problems.cvRequired();
        }
        switch (mailer.readiness(application.userId())) {
            case READY -> { }
            case NOT_LINKED -> throw Problems.gmailNotLinked();
            case NOT_CONFIGURED -> throw "gmail".equals(mailer.name())
                    ? Problems.gmailNotConfigured() : Problems.senderNotConfigured(mailer.name());
        }
    }

    private DailyCap capOrDefault(ApprovalContext context) {
        try {
            return context.cap();
        } catch (ApiException e) {
            return DailyCap.of(settings.defaultDailyCap(), settings.capZone());
        }
    }

    private ApprovalResult result(UUID userId, UUID id, ApprovalOutcome outcome, String detail) {
        return new ApprovalResult(id, outcome, view(userId, id), detail);
    }

    private ApplicationView view(UUID userId, UUID id) {
        return applications.findByIdAndUserId(id, userId)
                .map(a -> ApplicationView.of(a, ledger.state(id).map(Enum::name).orElse(null)))
                .orElse(null);
    }

    private static ApprovalOutcome outcomeOf(ApiException e) {
        return switch (e.status()) {
            case NOT_FOUND -> ApprovalOutcome.NOT_FOUND;
            case CONFLICT -> e.type().getPath().endsWith("invalid-transition")
                    ? ApprovalOutcome.NOT_APPROVABLE : ApprovalOutcome.BLOCKED;
            default -> ApprovalOutcome.BLOCKED;
        };
    }
}
