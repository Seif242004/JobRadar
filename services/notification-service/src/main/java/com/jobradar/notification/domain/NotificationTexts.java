package com.jobradar.notification.domain;

import com.jobradar.contracts.events.ApplicationStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Every user-facing message, in one place so the wording stays consistent and short. Plain text only:
 * each channel renders it its own way and nothing needs escaping. Links are paths inside the web app.
 */
public final class NotificationTexts {

    /** A warm batch lists this many postings; the rest are a count and a link. */
    public static final int MAX_BATCH_LINES = 5;

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH);

    private static final Map<ApplicationStatus, String> STATUS_TITLES = new EnumMap<>(Map.of(
            ApplicationStatus.REPLIED, "Reply received",
            ApplicationStatus.INTERVIEW, "Interview invitation",
            ApplicationStatus.OFFER, "Offer received",
            ApplicationStatus.REJECTED, "Application closed",
            ApplicationStatus.GHOSTED, "No answer yet"));

    private NotificationTexts() {}

    /** One posting in a warm batch. */
    public record BatchItem(UUID postingId, PostingInfo info, Double fitScore) {}

    public static NotificationDraft applyNow(UUID postingId, PostingInfo info, Double fit, Double atsScore,
            long ageMinutes) {
        String body = "Fit " + round(fit) + " · posted " + age(ageMinutes) + ". Your tailored CV is ready"
                + (atsScore == null ? "." : " (ATS keywords " + round(atsScore) + "%).");
        return new NotificationDraft(NotificationKind.APPLY_NOW, "Apply now: " + headline(info), body,
                postingLink(postingId), postingId, "APPLY_NOW:" + postingId);
    }

    public static NotificationDraft hotMatch(UUID postingId, PostingInfo info, Double fit, long ageMinutes) {
        String body = (fit == null ? "New" : "Fit " + round(fit)) + " · posted " + age(ageMinutes) + ".";
        return new NotificationDraft(NotificationKind.MATCH, "New top match: " + headline(info), body,
                postingLink(postingId), postingId, "MATCH:" + postingId);
    }

    /** @param day the last day to apply, in the user's own time zone */
    public static NotificationDraft savedClosing(UUID postingId, PostingInfo info, LocalDate day) {
        return new NotificationDraft(NotificationKind.SAVED_CLOSING, "Closing soon: " + headline(info),
                "You saved this job. The last day to apply is " + DAY.format(day) + ".", postingLink(postingId),
                postingId, "SAVED_CLOSING:" + postingId);
    }

    /** @param batchKey identifies the run (for example its start time), so a retried run is not a second batch */
    public static NotificationDraft warmBatch(List<BatchItem> items, String batchKey) {
        if (items.isEmpty()) {
            throw new IllegalArgumentException("a warm batch needs at least one posting");
        }
        String title = items.size() == 1 ? "1 new match" : items.size() + " new matches";
        StringBuilder body = new StringBuilder();
        for (BatchItem item : items.subList(0, Math.min(items.size(), MAX_BATCH_LINES))) {
            body.append("• ").append(headline(item.info()));
            if (item.fitScore() != null) {
                body.append(" (fit ").append(round(item.fitScore())).append(')');
            }
            body.append('\n');
        }
        if (items.size() > MAX_BATCH_LINES) {
            body.append("…and ").append(items.size() - MAX_BATCH_LINES).append(" more.");
        }
        return new NotificationDraft(NotificationKind.WARM_BATCH, title, body.toString().strip(), "/matches?band=ALL",
                null, "WARM_BATCH:" + batchKey);
    }

    public static NotificationDraft digest(DigestSummary s, LocalDate day) {
        List<String> lines = new ArrayList<>();
        if (s.newHot() > 0 || s.newWarm() > 0) {
            lines.add(plural(s.newHot(), "new top match", "new top matches") + " and "
                    + plural(s.newWarm(), "other new match", "other new matches") + " since yesterday");
        }
        if (s.pendingApprovals() > 0) {
            lines.add(plural(s.pendingApprovals(), "application", "applications") + " waiting for your approval");
        }
        if (s.followUpsDue() > 0) {
            lines.add(plural(s.followUpsDue(), "follow-up", "follow-ups") + " due");
        }
        String link = s.newHot() + s.newWarm() == 0 && s.pendingApprovals() > 0 ? "/applications" : "/matches";
        return new NotificationDraft(NotificationKind.DIGEST, "Your morning digest · " + DAY.format(day),
                String.join("\n", lines), link, null, "DIGEST:" + day);
    }

    public static NotificationDraft proposed(UUID applicationId, UUID postingId, PostingInfo info) {
        return new NotificationDraft(NotificationKind.PROPOSED, "An application is waiting for your approval",
                headline(info) + ". Review it in the queue.", "/applications", postingId, "PROPOSED:" + applicationId);
    }

    public static NotificationDraft sent(UUID applicationId, UUID postingId, PostingInfo info) {
        return new NotificationDraft(NotificationKind.SENT, "Application sent: " + headline(info),
                "We'll remind you to follow up if there is no answer in a week.", "/applications?tab=tracker",
                postingId, "SENT:" + applicationId);
    }

    /** Only changes the user did not cause themselves are worth a notification. */
    public static Optional<NotificationDraft> statusChanged(UUID applicationId, UUID postingId, PostingInfo info,
            ApplicationStatus to) {
        String title = STATUS_TITLES.get(to);
        if (title == null) {
            return Optional.empty();
        }
        NotificationKind kind = switch (to) {
            case REPLIED, INTERVIEW, OFFER -> NotificationKind.REPLY;
            default -> NotificationKind.STATUS_CHANGED;
        };
        return Optional.of(new NotificationDraft(kind, title + ": " + headline(info), null,
                "/applications?tab=tracker", postingId, "STATUS:" + applicationId + ":" + to));
    }

    public static NotificationDraft followUp(UUID applicationId, UUID postingId, PostingInfo info, long daysSinceSent) {
        return new NotificationDraft(NotificationKind.FOLLOW_UP, "Time to follow up: " + headline(info),
                "Sent " + daysSinceSent + " days ago and no answer yet. A short, polite follow-up helps.",
                "/applications?tab=tracker", postingId, "FOLLOW_UP:" + applicationId);
    }

    /** @param at when the interview is, in the user's own time zone */
    public static NotificationDraft interviewSoon(UUID applicationId, UUID postingId, PostingInfo info,
            LocalDateTime at) {
        return new NotificationDraft(NotificationKind.INTERVIEW,
                "Interview " + DAY.format(at) + " at " + TIME.format(at) + ": " + headline(info),
                "Practise the questions this job may bring, and check the address or the call link.",
                postingLink(postingId) + "?practise=1", postingId, "INTERVIEW:" + applicationId + ":" + at);
    }

    /** What POST /channels/{id}/test sends; never stored. */
    public static NotificationDraft test(ChannelKind channel) {
        return new NotificationDraft(NotificationKind.MATCH, "JobRadar test notification",
                "Your " + channelName(channel) + " channel works. Apply-now alerts will arrive here.", "/settings#channels",
                null, null);
    }

    public static String channelName(ChannelKind channel) {
        return switch (channel) {
            case NTFY -> "ntfy";
            case TELEGRAM -> "Telegram";
            case EMAIL -> "email";
            case WEB_PUSH -> "browser push";
        };
    }

    /** "just now", "1 minute ago", "12 minutes ago", "3 hours ago", "2 days ago". */
    public static String age(long minutes) {
        if (minutes < 1) {
            return "just now";
        }
        if (minutes < 60) {
            return plural((int) minutes, "minute", "minutes") + " ago";
        }
        long hours = minutes / 60;
        if (hours < 48) {
            return plural((int) hours, "hour", "hours") + " ago";
        }
        return plural((int) (hours / 24), "day", "days") + " ago";
    }

    private static String headline(PostingInfo info) {
        return info == null ? "a new posting" : info.headline();
    }

    private static String postingLink(UUID postingId) {
        return "/postings/" + postingId;
    }

    private static long round(Double value) {
        return value == null ? 0 : Math.round(value);
    }

    private static String plural(int n, String one, String many) {
        return n + " " + (n == 1 ? one : many);
    }
}
