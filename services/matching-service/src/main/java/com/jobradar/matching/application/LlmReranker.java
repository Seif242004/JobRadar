package com.jobradar.matching.application;

import com.jobradar.matching.application.port.ChatGateway;
import com.jobradar.matching.application.port.ChatGateway.Message;
import com.jobradar.matching.application.port.ChatGateway.Prompt;
import com.jobradar.matching.application.port.ChatGateway.Reply;
import com.jobradar.matching.application.port.DownstreamException;
import com.jobradar.matching.config.MatchingProperties;
import com.jobradar.matching.domain.NearBullet;
import com.jobradar.matching.domain.PostingSnapshot;
import com.jobradar.matching.domain.RerankVerdict;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The LLM rerank of v1, over llm-gateway: the posting and the user's nearest bullets go in, a fit and a
 * one-line reason come out, constrained by a JSON schema. An invalid reply is retried once with a nudge;
 * after that, or when the gateway refuses (budget spent, no provider) or only the offline mock answered, the
 * caller keeps the other signals.
 */
@Service
public class LlmReranker {

    private static final Logger log = LoggerFactory.getLogger(LlmReranker.class);

    static final String SYSTEM_PROMPT = """
            You score how well a candidate fits a job posting. You are given the posting and the \
            candidate's most relevant CV bullets. Judge only from these bullets; do not assume \
            skills that are not written there. Reply with one JSON object and nothing else: \
            {"fit": <integer 0-100>, "reason": "<one sentence, at most 140 characters>"}""";

    static final String RETRY_PROMPT = """
            That reply was not a valid JSON object for the schema. Reply with only \
            {"fit": <integer 0-100>, "reason": "<one sentence, at most 140 characters>"}.""";

    static final Map<String, Object> SCHEMA = Map.of(
            "type", "object",
            "properties", Map.of(
                    "fit", Map.of("type", "integer", "minimum", 0, "maximum", 100),
                    "reason", Map.of("type", "string", "minLength", 1, "maxLength", RerankVerdict.MAX_REASON_CHARS)),
            "required", List.of("fit", "reason"),
            "additionalProperties", false);

    /** Models sometimes wrap the object in code fences or prose: take the first {...}. */
    private static final Pattern JSON_OBJECT = Pattern.compile("\\{.*}", Pattern.DOTALL);

    private final ChatGateway chat;
    private final MatchingProperties properties;
    private final JsonMapper json;
    private final LongSupplier nanoTime;
    /** Start times of the reranks in the last minute, oldest first. */
    private final Deque<Long> recent = new ArrayDeque<>();

    @Autowired
    public LlmReranker(ChatGateway chat, MatchingProperties properties, JsonMapper json) {
        this(chat, properties, json, System::nanoTime);
    }

    LlmReranker(ChatGateway chat, MatchingProperties properties, JsonMapper json, LongSupplier nanoTime) {
        this.chat = chat;
        this.properties = properties;
        this.json = json;
        this.nanoTime = nanoTime;
    }

    public Outcome rerank(UUID userId, PostingSnapshot posting, List<NearBullet> nearest) {
        if (!takeSlot()) {
            return new Outcome(Optional.empty(), null, "llm:rate-limited");
        }
        List<Message> messages = new ArrayList<>(List.of(
                new Message("system", SYSTEM_PROMPT),
                new Message("user", userPrompt(posting, nearest))));
        String model = null;
        try {
            for (int attempt = 1; attempt <= 2; attempt++) {
                Reply reply = chat.complete(prompt(userId, messages));
                model = reply.model();
                if (reply.fromMock()) {
                    // Leave the blend to the embedding and the ranker instead of scoring every match 0.
                    return new Outcome(Optional.empty(), model, "llm:mock");
                }
                Optional<RerankVerdict> verdict = parse(reply.content());
                if (verdict.isPresent()) {
                    return new Outcome(verdict, model, null);
                }
                log.info("LLM rerank reply for posting {} was invalid (attempt {})", posting.id(), attempt);
                messages.add(new Message("assistant", reply.content() == null ? "" : reply.content()));
                messages.add(new Message("user", RETRY_PROMPT));
            }
            return new Outcome(Optional.empty(), model, "llm:invalid-response");
        } catch (DownstreamException e) {
            log.info("LLM rerank skipped for posting {}: {}", posting.id(), e.getMessage());
            return new Outcome(Optional.empty(), model, "llm:" + e.reason());
        }
    }

    /** A sliding one-minute window; false when {@code perMinute} reranks already started in it. */
    private synchronized boolean takeSlot() {
        long now = nanoTime.getAsLong();
        long windowStart = now - TimeUnit.MINUTES.toNanos(1);
        while (!recent.isEmpty() && recent.peekFirst() <= windowStart) {
            recent.pollFirst();
        }
        if (recent.size() >= properties.rerank().perMinute()) {
            return false;
        }
        recent.addLast(now);
        return true;
    }

    private Prompt prompt(UUID userId, List<Message> messages) {
        return new Prompt(userId, "rerank", List.copyOf(messages), "rerank_verdict", SCHEMA,
                properties.rerank().maxTokens());
    }

    static String userPrompt(PostingSnapshot posting, List<NearBullet> nearest) {
        return "POSTING\n" + posting.modelText() + "\n\nCANDIDATE BULLETS\n"
                + nearest.stream().map(bullet -> "- " + bullet.text()).collect(Collectors.joining("\n"));
    }

    Optional<RerankVerdict> parse(String content) {
        Matcher matcher = JSON_OBJECT.matcher(content == null ? "" : content);
        if (!matcher.find()) {
            return Optional.empty();
        }
        try {
            JsonNode node = json.readTree(matcher.group());
            JsonNode fit = node.path("fit");
            JsonNode reason = node.path("reason");
            if (!fit.isNumber() || !reason.isString()) {
                return Optional.empty();
            }
            return RerankVerdict.validate(fit.numberValue(), reason.stringValue());
        } catch (JacksonException e) {
            return Optional.empty();
        }
    }

    /**
     * @param verdict  the validated verdict, when there is one
     * @param model    the model that answered, when any did
     * @param degraded why there is no verdict ({@code llm:budget-exhausted}, {@code llm:invalid-response}, ...)
     */
    public record Outcome(Optional<RerankVerdict> verdict, String model, String degraded) {}
}
