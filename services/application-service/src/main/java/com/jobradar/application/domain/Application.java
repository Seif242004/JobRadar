package com.jobradar.application.domain;

import com.jobradar.contracts.UuidV7;
import com.jobradar.contracts.events.ApplicationStatus;
import com.jobradar.contracts.events.ApplyChannel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One application of one user to one posting (unique per pair). Status changes only through
 * {@link #transitionTo}, which checks the {@link ApplicationStateMachine} and returns the history row
 * the caller must store, so a status can never change without leaving a trace.
 */
@Entity
@Table(name = "application")
public class Application {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "posting_id", nullable = false, updatable = false)
    private UUID postingId;

    @Column(name = "cv_version_id")
    private UUID cvVersionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ApplyChannel channel;

    private String target;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ApplicationStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "proposed_by", nullable = false, updatable = false)
    private ProposedBy proposedBy;

    @Column(name = "cover_note")
    private String coverNote;

    /** The user's own notes; nobody else sees them and nothing sends them. */
    private String notes;

    @Column(name = "interview_at")
    private Instant interviewAt;

    /** The interview time the user has already been reminded of. */
    @Column(name = "interview_reminded_for")
    private Instant interviewRemindedFor;

    @Column(name = "posting_title")
    private String postingTitle;

    @Column(name = "company_name")
    private String companyName;

    @Column(name = "posting_source")
    private String postingSource;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "external_message_id")
    private String externalMessageId;

    @Column(name = "last_send_error")
    private String lastSendError;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    // A wrapper, so Spring Data sees a new entity (null version) and persists without a SELECT first.
    @Version
    private Long version;

    protected Application() {}

    private Application(UUID userId, PostingFacts posting, UUID cvVersionId, ApplyChannel channel, String target,
            String coverNote, ProposedBy proposedBy, Instant now) {
        this.id = UuidV7.next();
        this.userId = Objects.requireNonNull(userId, "userId");
        this.postingId = Objects.requireNonNull(posting.postingId(), "postingId");
        this.cvVersionId = cvVersionId;
        this.channel = Objects.requireNonNull(channel, "channel");
        this.target = target;
        this.status = ApplicationStatus.PROPOSED;
        this.proposedBy = Objects.requireNonNull(proposedBy, "proposedBy");
        this.coverNote = blankToNull(coverNote);
        this.postingTitle = posting.title();
        this.companyName = posting.companyName();
        this.postingSource = posting.source();
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** A new proposal, waiting in the review queue. Store {@link #creationEntry} with it. */
    public static Application propose(UUID userId, PostingFacts posting, UUID cvVersionId, ApplyChannel channel,
            String target, String coverNote, ProposedBy proposedBy, Instant now) {
        return new Application(userId, posting, cvVersionId, channel, target, coverNote, proposedBy, now);
    }

    /** The history row for the creation itself ({@code null → PROPOSED}). */
    public HistoryEntry creationEntry(Actor actor, String note) {
        return new HistoryEntry(id, userId, null, ApplicationStatus.PROPOSED, actor, note, createdAt);
    }

    /**
     * Moves to {@code to} and returns the history row to append.
     *
     * @throws IllegalTransitionException when the lifecycle has no such edge
     */
    public HistoryEntry transitionTo(ApplicationStatus to, Actor actor, String note, Instant now) {
        ApplicationStatus from = status;
        if (!ApplicationStateMachine.allows(from, to)) {
            throw new IllegalTransitionException(from, to);
        }
        status = to;
        updatedAt = now;
        switch (to) {
            case APPROVED -> approvedAt = now;
            // Reaching the employer by the user's own hand counts as sent: follow-ups and the
            // "interviews within N days" metric start from this moment for both paths.
            case APPLIED_MANUALLY -> sentAt = now;
            default -> { }
        }
        return new HistoryEntry(id, userId, from, to, actor, blankToNull(note), now);
    }

    /**
     * Takes back the last change, for a card dropped on the wrong stage. {@code last} is the newest history
     * row, which the caller deletes, and {@code before} the one it returns to.
     */
    public void undo(HistoryEntry last, HistoryEntry before) {
        if (!mayUndo(last)) {
            throw new IllegalStateException("nothing to take back");
        }
        if (last.toStatus() == ApplicationStatus.APPLIED_MANUALLY) {
            sentAt = null;
        }
        status = last.fromStatus();
        updatedAt = before.occurredAt();
    }

    /**
     * Only a change the user made by hand can be taken back: an approval or a sent email cannot, and an
     * approved email that was withdrawn stays withdrawn, so that taking a step back never sends anything.
     */
    public boolean mayUndo(HistoryEntry last) {
        return last.toStatus() == status && last.actor() == Actor.USER && last.fromStatus() != null
                && status != ApplicationStatus.APPROVED && status != ApplicationStatus.SENT
                && !(isEmail() && last.fromStatus() == ApplicationStatus.APPROVED);
    }

    /**
     * The user applied on another day than the one they wrote it down. Only for an application sent by hand:
     * when an email left is not theirs to change.
     */
    public void appliedOn(Instant when) {
        if (!sentByHand()) {
            throw new IllegalStateException("only an application the user sent themselves has a date to correct");
        }
        if (status == ApplicationStatus.APPLIED_MANUALLY) {
            updatedAt = when;
        }
        sentAt = when;
    }

    public boolean sentByHand() {
        return sentAt != null && externalMessageId == null && status != ApplicationStatus.SENT;
    }

    /** Notes and the interview time leave {@code updatedAt} alone: it says how old the stage is. */
    public void writeNotes(String text) {
        notes = blankToNull(text);
    }

    public void planInterview(Instant at) {
        interviewAt = at;
    }

    /** The planned time needs no (further) reminder. */
    public void interviewReminded() {
        interviewRemindedFor = interviewAt;
    }

    public boolean interviewReminderDue() {
        return status == ApplicationStatus.INTERVIEW && interviewAt != null && !interviewAt.equals(interviewRemindedFor);
    }

    /** The email left through the sender; {@code messageId} is the provider's id for it. */
    public HistoryEntry markSent(String messageId, Instant now) {
        HistoryEntry entry = transitionTo(ApplicationStatus.SENT, Actor.SYSTEM, null, now);
        sentAt = now;
        externalMessageId = messageId;
        lastSendError = null;
        return entry;
    }

    public void recordSendFailure(String reason, Instant now) {
        lastSendError = reason;
        updatedAt = now;
    }

    /** The note the user reviews before approving; editable only while the application is a proposal. */
    public void editCoverNote(String note, Instant now) {
        if (status != ApplicationStatus.PROPOSED) {
            throw new IllegalStateException("the cover note can only change while the application is PROPOSED");
        }
        coverNote = blankToNull(note);
        updatedAt = now;
    }

    /** A newer tailored CV for a proposal that has not been approved yet replaces the old one. */
    public boolean attachCv(UUID newCvVersionId, Instant now) {
        if (status != ApplicationStatus.PROPOSED || Objects.equals(cvVersionId, newCvVersionId)) {
            return false;
        }
        cvVersionId = newCvVersionId;
        updatedAt = now;
        return true;
    }

    public boolean isEmail() {
        return channel == ApplyChannel.EMAIL;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    public UUID id() {
        return id;
    }

    public UUID userId() {
        return userId;
    }

    public UUID postingId() {
        return postingId;
    }

    public UUID cvVersionId() {
        return cvVersionId;
    }

    public ApplyChannel channel() {
        return channel;
    }

    public String target() {
        return target;
    }

    public ApplicationStatus status() {
        return status;
    }

    public ProposedBy proposedBy() {
        return proposedBy;
    }

    public String coverNote() {
        return coverNote;
    }

    public String notes() {
        return notes;
    }

    public Instant interviewAt() {
        return interviewAt;
    }

    public String postingTitle() {
        return postingTitle;
    }

    public String companyName() {
        return companyName;
    }

    public String postingSource() {
        return postingSource;
    }

    public Instant approvedAt() {
        return approvedAt;
    }

    public Instant sentAt() {
        return sentAt;
    }

    public String externalMessageId() {
        return externalMessageId;
    }

    public String lastSendError() {
        return lastSendError;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }
}
