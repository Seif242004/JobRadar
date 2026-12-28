package com.jobradar.agent.application.prompt;

import com.jobradar.agent.application.port.DownstreamException;
import com.jobradar.agent.application.port.ProfileApi;
import com.jobradar.agent.domain.ConversationMode;
import com.jobradar.agent.domain.chat.ToolResultEnvelope;
import java.time.Clock;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

/**
 * Builds the system prompt of one run: the mode's versioned template, today's date and time in the
 * user's market timezone (Africa/Cairo), and a short summary of the user's job preferences, read fresh
 * from profile-service so a change of preferences takes effect on the next message.
 */
public final class SystemPrompts {

    private static final Logger log = LoggerFactory.getLogger(SystemPrompts.class);

    /**
     * The prompt text and the version that produced it (stored on the run).
     *
     * @param cvShared the user agreed that the model may read their CV
     */
    public record Rendered(String version, String text, boolean cvShared) {}

    private record About(String preferences, boolean cvShared) {}

    private final PromptLibrary library;
    private final ProfileApi profile;
    private final Clock clock;
    private final ZoneId zone;

    public SystemPrompts(PromptLibrary library, ProfileApi profile, Clock clock, ZoneId zone) {
        this.library = library;
        this.profile = profile;
        this.clock = clock;
        this.zone = zone;
    }

    public static String versionFor(ConversationMode mode) {
        return mode == ConversationMode.CV_BUILDER ? PromptLibrary.CV_BUILDER : PromptLibrary.AGENT_SYSTEM;
    }

    /** @param postingId the posting the user has open, when the message was sent from one; may be null */
    public Rendered render(ConversationMode mode, UUID postingId) {
        ZonedDateTime now = ZonedDateTime.now(clock).withZoneSameInstant(zone);
        Map<String, String> values = new HashMap<>();
        values.put("today", now.toLocalDate().toString());
        values.put("weekday", now.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH));
        values.put("time", now.format(DateTimeFormatter.ofPattern("HH:mm")));
        values.put("timezone", zone.getId());
        About about = about();
        values.put("preferences", about.preferences());
        values.put("postingId", postingId == null ? "" : postingId.toString());
        String version = versionFor(mode);
        return new Rendered(version, library.render(version, values), about.cvShared());
    }

    /** The preferences as a few lines; the prompt still works (and says so) when profile-service is down. */
    private About about() {
        JsonNode me;
        try {
            me = profile.me();
        } catch (DownstreamException e) {
            log.warn("Profile unavailable for the system prompt: {}", e.getMessage());
            return new About(
                    "(The user's preferences could not be loaded right now; call get_profile if you need them.)", false);
        }
        JsonNode preferences = me.path("preferences");
        return new About(summarize(preferences), preferences.path("aiConsent").asBoolean(false));
    }

    static String summarize(JsonNode p) {
        if (p == null || !p.isObject() || p.isEmpty()) {
            return "(The user has not set preferences yet.)";
        }
        List<String> lines = new ArrayList<>();
        line(lines, "Roles", list(p.path("roles")));
        line(lines, "Levels", list(p.path("levels")));
        line(lines, "Cities", list(p.path("cities")));
        line(lines, "Work arrangement", list(p.path("remote")));
        line(lines, "Job types", list(p.path("jobTypes")));
        if (p.path("maxPostingAgeDays").isNumber()) {
            lines.add("- Postings no older than " + p.get("maxPostingAgeDays").asInt() + " days");
        }
        line(lines, "Avoid postings mentioning", list(p.path("excludeKeywords")));
        if (p.path("dailyApplicationCap").isNumber()) {
            lines.add("- Daily application cap: " + p.get("dailyApplicationCap").asInt());
        }
        // The user's own text, but it still must not be able to pose as our prompt structure.
        return lines.isEmpty() ? "(The user has not set preferences yet.)"
                : ToolResultEnvelope.sanitize(String.join("\n", lines));
    }

    private static void line(List<String> lines, String label, String value) {
        if (!value.isEmpty()) {
            lines.add("- " + label + ": " + value);
        }
    }

    private static String list(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(v -> {
            if (v.isString() && !v.asString().isBlank()) {
                values.add(v.asString().strip());
            }
        });
        return String.join(", ", values);
    }
}
