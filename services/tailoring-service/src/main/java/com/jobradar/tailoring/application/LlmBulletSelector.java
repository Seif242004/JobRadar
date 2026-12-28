package com.jobradar.tailoring.application;

import com.jobradar.tailoring.application.port.ChatGateway;
import com.jobradar.tailoring.application.port.ChatGateway.Message;
import com.jobradar.tailoring.application.port.DownstreamException;
import com.jobradar.tailoring.domain.Posting;
import com.jobradar.tailoring.domain.ats.PostingKeywords;
import com.jobradar.tailoring.domain.profile.BaseCv;
import com.jobradar.tailoring.domain.profile.Profile;
import com.jobradar.tailoring.domain.profile.ProfileBullet;
import com.jobradar.tailoring.domain.selection.HeadlineOptions;
import com.jobradar.tailoring.domain.selection.SelectionValidator;
import com.jobradar.tailoring.domain.selection.ValidationResult;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Asks the LLM which of the user's bullets suit the posting, most relevant first, and which of the
 * user's own headline lines to print. The model answers with references only; it is never asked to
 * write, rephrase or shorten anything, and nothing it writes is ever printed.
 *
 * <p>Bullets are listed with short references ({@code b1}, {@code b2}, …) rather than UUIDs: a
 * 36-character ID is easy for a model to garble, a short one is not, and it costs a tenth of the
 * tokens. Every reference is resolved back to a profile bullet and the result goes through the
 * no-invention {@link SelectionValidator}. An answer that fails is retried once with the problems
 * listed; a second failure (or an unavailable model) hands over to the deterministic selector. So does a
 * user who has not agreed that an AI model may read their CV lines: then nothing is sent.
 */
public class LlmBulletSelector {

    private static final Logger log = LoggerFactory.getLogger(LlmBulletSelector.class);

    static final String PURPOSE = "tailor";
    static final String SCHEMA_NAME = "cv_selection";

    static final String SYSTEM = """
            You choose the content of a one-page CV for one job posting. You get the posting and the \
            candidate's own CV bullets, each with a reference in square brackets such as [b3], and the \
            candidate's own headline lines with references such as [h1].
            Pick the bullets that best fit the posting, most relevant first: usually 12 to 25 bullets, \
            at most 3 from one job or project, plus the skill rows that fit the role. Bullets marked \
            (base CV) are the candidate's own choice for this kind of role; prefer them when equally relevant.
            You may pick one headline reference, or null.
            Use only references from the lists. Never write, rephrase, shorten or add any text: you only \
            return references.
            Reply with one JSON object and nothing else: {"bulletIds": ["b3", "b1"], "headlineId": "h1"}""";

    static final Map<String, Object> SCHEMA = Map.of(
            "type", "object",
            "properties", Map.of(
                    "bulletIds", Map.of("type", "array", "items", Map.of("type", "string")),
                    "headlineId", Map.of("type", List.of("string", "null"))),
            "required", List.of("bulletIds", "headlineId"),
            "additionalProperties", false);

    /** The model's answer, after validation, or why the caller must use the fallback. */
    public sealed interface Outcome {

        record Chosen(List<UUID> bulletIds, Optional<HeadlineOptions.Option> headline, String model, int attempts)
                implements Outcome {}

        record Unusable(String reason) implements Outcome {}
    }

    private final ChatGateway chat;
    private final SelectionValidator validator;
    private final JsonMapper json;
    private final int maxTokens;
    private final int maxPostingChars;

    public LlmBulletSelector(ChatGateway chat, SelectionValidator validator, JsonMapper json, int maxTokens,
            int maxPostingChars) {
        this.chat = chat;
        this.validator = validator;
        this.json = json;
        this.maxTokens = maxTokens;
        this.maxPostingChars = maxPostingChars;
    }

    public Outcome select(Profile profile, Posting posting, PostingKeywords keywords, Optional<BaseCv> baseCv,
            HeadlineOptions headlines) {
        if (!profile.aiConsent()) {
            return new Outcome.Unusable("llm:not-agreed");
        }
        Catalog catalog = Catalog.of(profile, headlines);
        if (catalog.bullets().isEmpty()) {
            return new Outcome.Unusable("no-bullets");
        }
        List<Message> messages = new ArrayList<>();
        messages.add(Message.system(SYSTEM));
        messages.add(Message.user(prompt(posting, keywords, profile, catalog, baseCv)));
        for (int attempt = 1; attempt <= 2; attempt++) {
            ChatGateway.Reply reply;
            try {
                reply = chat.complete(new ChatGateway.Prompt(profile.userId(), PURPOSE, List.copyOf(messages),
                        SCHEMA_NAME, SCHEMA, maxTokens));
            } catch (DownstreamException e) {
                log.info("LLM not available for tailoring user={} reason={}", profile.userId(), e.reason());
                return new Outcome.Unusable("llm:" + e.reason());
            }
            if (reply.fromMock()) {
                return new Outcome.Unusable("llm:mock");
            }
            Answer answer = parse(reply.content(), catalog);
            List<String> problems = new ArrayList<>(answer.problems());
            if (problems.isEmpty()) {
                ValidationResult result = validator.validate(answer.bulletIds(),
                        answer.headline().map(HeadlineOptions.Option::bulletId), profile);
                result.problems().forEach(p -> problems.add(catalog.toRefs(p)));
            }
            if (problems.isEmpty()) {
                return new Outcome.Chosen(answer.bulletIds(), answer.headline(), reply.model(), attempt);
            }
            log.warn("LLM bullet selection rejected user={} attempt={} problems={}", profile.userId(), attempt,
                    String.join("; ", problems));
            messages.add(Message.assistant(reply.content() == null ? "" : reply.content()));
            messages.add(Message.user("Your answer was rejected: " + String.join("; ", problems)
                    + ". Answer again with references from the lists only, as one JSON object."));
        }
        return new Outcome.Unusable("llm:invalid-output");
    }

    String prompt(Posting posting, PostingKeywords keywords, Profile profile, Catalog catalog, Optional<BaseCv> baseCv) {
        Set<UUID> inBaseCv = baseCv.map(cv -> Set.copyOf(cv.bulletIds())).orElse(Set.of());
        String description = posting.description();
        if (description.length() > maxPostingChars) {
            description = description.substring(0, maxPostingChars);
        }
        StringBuilder text = new StringBuilder("POSTING\n").append(posting.title());
        if (posting.companyName() != null) {
            text.append(" at ").append(posting.companyName());
        }
        text.append('\n').append(description).append('\n');
        if (!keywords.isEmpty()) {
            text.append("Keywords: ").append(String.join(", ", keywords.texts())).append('\n');
        }
        text.append("\nBULLETS\n");
        catalog.bullets().forEach((ref, bullet) -> {
            text.append('[').append(ref).append("] (").append(bullet.section().name().toLowerCase(Locale.ROOT));
            if (bullet.group() != null) {
                text.append(" · ").append(bullet.group());
            }
            text.append(')');
            if (inBaseCv.contains(bullet.id())) {
                text.append(" (base CV)");
            }
            text.append(' ').append(bullet.text()).append('\n');
        });
        if (!catalog.headlines().isEmpty()) {
            text.append("\nHEADLINES\n");
            catalog.headlines().forEach((ref, option) -> text.append('[').append(ref).append("] ")
                    .append(option.text()).append('\n'));
        }
        return text.toString();
    }

    /** Reads the answer, tolerating code fences or prose around the JSON object. */
    Answer parse(String reply, Catalog catalog) {
        String content = reply == null ? "" : reply;
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        if (start < 0 || end < start) {
            return Answer.invalid("the reply was not the JSON object asked for");
        }
        JsonNode root;
        try {
            root = json.readTree(content.substring(start, end + 1));
        } catch (RuntimeException e) {
            return Answer.invalid("the reply was not valid JSON");
        }
        JsonNode ids = root.has("bulletIds") ? root.path("bulletIds") : root.path("bullet_ids");
        if (!ids.isArray()) {
            return Answer.invalid("bulletIds must be an array of references");
        }
        List<UUID> bulletIds = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (JsonNode id : ids) {
            // Anything that is not a reference string makes the whole reply unusable rather than repaired.
            if (!id.isString()) {
                return Answer.invalid("every entry of bulletIds must be a reference string such as \"b1\"");
            }
            catalog.resolveBullet(id.asString()).ifPresentOrElse(bulletIds::add,
                    () -> problems.add(id.asString() + " is not one of the listed bullet references"));
        }
        Optional<HeadlineOptions.Option> headline = Optional.empty();
        JsonNode headlineNode = root.has("headlineId") ? root.path("headlineId") : root.path("headline_id");
        if (headlineNode.isString() && !headlineNode.asString().isBlank()) {
            headline = catalog.resolveHeadline(headlineNode.asString());
            if (headline.isEmpty()) {
                problems.add(headlineNode.asString() + " is not one of the listed headline references");
            }
        } else if (!headlineNode.isMissingNode() && !headlineNode.isNull() && !headlineNode.isString()) {
            problems.add("headlineId must be a reference string or null");
        }
        return new Answer(bulletIds, headline, problems);
    }

    record Answer(List<UUID> bulletIds, Optional<HeadlineOptions.Option> headline, List<String> problems) {
        static Answer invalid(String problem) {
            return new Answer(List.of(), Optional.empty(), List.of(problem));
        }
    }

    /** The short references shown to the model, and their way back to profile IDs. */
    record Catalog(Map<String, ProfileBullet> bullets, Map<String, HeadlineOptions.Option> headlines) {

        static Catalog of(Profile profile, HeadlineOptions options) {
            Map<String, ProfileBullet> bullets = new LinkedHashMap<>();
            Set<UUID> headlineBullets = new HashSet<>();
            options.options().forEach(o -> {
                if (o.bulletId() != null) {
                    headlineBullets.add(o.bulletId());
                }
            });
            int n = 1;
            for (ProfileBullet bullet : profile.selectableBullets()) {
                // A one-line summary is offered as a headline, not as a bullet.
                if (!headlineBullets.contains(bullet.id())) {
                    bullets.put("b" + n++, bullet);
                }
            }
            Map<String, HeadlineOptions.Option> headlines = new LinkedHashMap<>();
            int h = 1;
            for (HeadlineOptions.Option option : options.options()) {
                headlines.put("h" + h++, option);
            }
            return new Catalog(bullets, headlines);
        }

        /** A listed reference, or a profile UUID echoed back (validated like any other ID). */
        Optional<UUID> resolveBullet(String ref) {
            String key = ref.strip().toLowerCase(Locale.ROOT).replaceAll("^\\[|]$", "");
            ProfileBullet bullet = bullets.get(key);
            if (bullet != null) {
                return Optional.of(bullet.id());
            }
            try {
                return Optional.of(UUID.fromString(key));
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
        }

        Optional<HeadlineOptions.Option> resolveHeadline(String ref) {
            String key = ref.strip().toLowerCase(Locale.ROOT).replaceAll("^\\[|]$", "");
            return Optional.ofNullable(headlines.get(key));
        }

        /** Rewrites the validator's UUIDs as the references the model knows. */
        String toRefs(String problem) {
            String result = problem;
            for (Map.Entry<String, ProfileBullet> entry : bullets.entrySet()) {
                result = result.replace(entry.getValue().id().toString(), entry.getKey());
            }
            for (Map.Entry<String, HeadlineOptions.Option> entry : headlines.entrySet()) {
                if (entry.getValue().bulletId() != null) {
                    result = result.replace(entry.getValue().bulletId().toString(), entry.getKey());
                }
            }
            return result;
        }
    }
}
