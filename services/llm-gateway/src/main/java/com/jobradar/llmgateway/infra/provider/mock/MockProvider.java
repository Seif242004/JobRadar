package com.jobradar.llmgateway.infra.provider.mock;

import com.jobradar.llmgateway.application.port.ChatProvider;
import com.jobradar.llmgateway.application.port.EmbeddingProvider;
import com.jobradar.llmgateway.application.port.ProviderCapabilities;
import com.jobradar.llmgateway.domain.Capability;
import com.jobradar.llmgateway.domain.ChatChunk;
import com.jobradar.llmgateway.domain.ChatMessage;
import com.jobradar.llmgateway.domain.ChatRequest;
import com.jobradar.llmgateway.domain.ChatResponse;
import com.jobradar.llmgateway.domain.EmbeddingRequest;
import com.jobradar.llmgateway.domain.EmbeddingResponse;
import com.jobradar.llmgateway.domain.FinishReason;
import com.jobradar.llmgateway.domain.ModelSpec;
import com.jobradar.llmgateway.domain.ResponseFormat;
import com.jobradar.llmgateway.domain.Role;
import com.jobradar.llmgateway.domain.TokenEstimator;
import com.jobradar.llmgateway.domain.ToolCall;
import com.jobradar.llmgateway.domain.ToolChoice;
import com.jobradar.llmgateway.domain.ToolDefinition;
import com.jobradar.llmgateway.domain.Usage;
import com.jobradar.llmgateway.domain.VectorFitter;
import com.jobradar.llmgateway.infra.provider.ProviderSettings;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A deterministic, offline provider for tests, CI and demos without any key. Same input, same output:
 *
 * <ul>
 *   <li>scripted rules (from configuration and a classpath YAML) match the last user message and answer
 *       with text or a tool call;</li>
 *   <li>a forced tool choice calls that tool with arguments built from its schema;</li>
 *   <li>a JSON response format gets a value built from the schema;</li>
 *   <li>{@code 2 + 3} or {@code sum 1, 2, 3} is summed; anything else is echoed back;</li>
 *   <li>after a tool result it summarises the result instead of calling the tool again, so agent loops end.</li>
 * </ul>
 *
 * Embeddings are a hashed bag of words and character trigrams, normalised, so texts that share words
 * are close in cosine terms (useful for demo matching) while staying fully reproducible.
 */
public class MockProvider implements ChatProvider, EmbeddingProvider {

    private static final Pattern TOOL_NAME = Pattern.compile("<tool_result name=\"([a-z0-9_]+)\"");
    private static final Pattern TOOL_SUMMARY = Pattern.compile("\"summary\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.){1,200})\"");

    private static final ProviderCapabilities CAPABILITIES = new ProviderCapabilities(EnumSet.allOf(Capability.class));
    private static final Pattern EXPRESSION = Pattern.compile(
            "^\\s*(?:what\\s+is\\s+)?(-?\\d+(?:\\.\\d+)?(?:\\s*\\+\\s*-?\\d+(?:\\.\\d+)?)+)\\s*\\??\\s*$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SUM_COMMAND = Pattern.compile("^\\s*(?:sum|add)\\b(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMBER = Pattern.compile("-?\\d+(?:\\.\\d+)?");
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+");
    private static final int DEFAULT_DIMENSIONS = 1024;

    private final ProviderSettings settings;
    private final JsonMapper json;
    private final List<MockRule> rules;

    public MockProvider(ProviderSettings settings, JsonMapper json, List<MockRule> rules) {
        this.settings = settings;
        this.json = json;
        this.rules = List.copyOf(rules);
    }

    @Override
    public String id() {
        return settings.id();
    }

    @Override
    public ProviderCapabilities capabilities() {
        return CAPABILITIES;
    }

    @Override
    public ChatResponse chat(ChatRequest request) {
        ChatMessage answer = answer(request);
        int input = TokenEstimator.estimateChars(request.approximateCharacters());
        int output = TokenEstimator.estimate(answer.content()) + answer.toolCalls().size() * 8;
        FinishReason finish = answer.hasToolCalls() ? FinishReason.TOOL_CALLS : FinishReason.STOP;
        return new ChatResponse("mock-" + Integer.toHexString(request.lastUserText().hashCode()), request.model(), answer,
                finish, Usage.tokens(input, output));
    }

    @Override
    public Stream<ChatChunk> stream(ChatRequest request) {
        ChatResponse response = chat(request);
        List<ChatChunk> chunks = new ArrayList<>();
        // Split after each space so the joined tokens reproduce the text exactly.
        Matcher piece = Pattern.compile("\\S*\\s*").matcher(response.message().content());
        while (piece.find()) {
            if (!piece.group().isEmpty()) {
                chunks.add(new ChatChunk.Token(piece.group()));
            }
        }
        response.message().toolCalls().forEach(call -> chunks.add(new ChatChunk.ToolCallReady(call)));
        chunks.add(new ChatChunk.Finished(response.finishReason(), response.usage()));
        return chunks.stream();
    }

    @Override
    public EmbeddingResponse embed(EmbeddingRequest request) {
        int dimensions = request.dimensions() != null ? request.dimensions()
                : settings.models().stream().filter(m -> m.id().equals(request.model())).findFirst()
                        .map(ModelSpec::dimensions).filter(d -> d != null && d > 0).orElse(DEFAULT_DIMENSIONS);
        List<float[]> vectors = request.inputs().stream().map(text -> embed(text, dimensions)).toList();
        int tokens = request.inputs().stream().mapToInt(TokenEstimator::estimate).sum();
        return new EmbeddingResponse(request.model(), vectors, Usage.tokens(tokens, 0));
    }

    /**
     * Answers after a tool ran the way a model would: from the tool's own one-line summary, not by pasting the
     * wrapped result back. The agent wraps every result as {@code <tool_result name="...">} around a JSON envelope
     * with a {@code summary}; anything else falls back to a short excerpt.
     */
    static String afterTool(String content) {
        Matcher name = TOOL_NAME.matcher(content);
        Matcher summary = TOOL_SUMMARY.matcher(content);
        if (summary.find()) {
            String tool = name.find() ? name.group(1).replace('_', ' ') : "the tool";
            String said = summary.group(1).replace("\\\"", "\"").strip();
            return "I checked " + tool + ": " + said + ". The details are listed above.";
        }
        return "Here is what the tool returned: " + abbreviate(content, 300);
    }

    ChatMessage answer(ChatRequest request) {
        ChatMessage last = request.messages().getLast();
        if (last.role() == Role.TOOL) {
            return ChatMessage.assistant(request.wantsJson() ? jsonFor(request) : afterTool(last.content()));
        }
        String text = request.lastUserText();
        for (MockRule rule : rules) {
            if (!rule.matches(text)) {
                continue;
            }
            Optional<ToolDefinition> tool = offered(request, rule.toolName());
            if (tool.isPresent()) {
                return toolCall(tool.get(), rule.toolArguments() != null ? rule.toolArguments()
                        : SchemaExamples.example(tool.get().parameters()), 0);
            }
            if (rule.reply() != null) {
                return ChatMessage.assistant(request.wantsJson() && !isJson(rule.reply()) ? jsonFor(request) : rule.reply());
            }
        }
        if (!request.tools().isEmpty()) {
            ToolChoice choice = request.toolChoice();
            if (choice.mode() == ToolChoice.Mode.TOOL || choice.mode() == ToolChoice.Mode.REQUIRED) {
                ToolDefinition tool = choice.mode() == ToolChoice.Mode.TOOL
                        ? request.tools().stream().filter(t -> t.name().equals(choice.name())).findFirst().orElseThrow()
                        : request.tools().getFirst();
                return toolCall(tool, SchemaExamples.example(tool.parameters()), 0);
            }
        }
        if (request.wantsJson()) {
            return ChatMessage.assistant(jsonFor(request));
        }
        return ChatMessage.assistant(arithmetic(text).orElse("Echo: " + text));
    }

    private Optional<ToolDefinition> offered(ChatRequest request, String name) {
        if (name == null || request.toolChoice().mode() == ToolChoice.Mode.NONE) {
            return Optional.empty();
        }
        return request.tools().stream().filter(t -> t.name().equals(name)).findFirst();
    }

    private ChatMessage toolCall(ToolDefinition tool, JsonNode arguments, int index) {
        String id = "call_mock_" + index + "_" + Integer.toHexString((tool.name() + arguments).hashCode());
        return ChatMessage.assistant("", List.of(new ToolCall(id, tool.name(), arguments)));
    }

    private String jsonFor(ChatRequest request) {
        ResponseFormat.JsonSchema schema = (ResponseFormat.JsonSchema) request.responseFormat();
        return json.writeValueAsString(SchemaExamples.example(schema.schema()));
    }

    private boolean isJson(String text) {
        try {
            json.readTree(text);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    static Optional<String> arithmetic(String text) {
        String numbers;
        Matcher expression = EXPRESSION.matcher(text);
        Matcher command = SUM_COMMAND.matcher(text);
        if (expression.matches()) {
            numbers = expression.group(1);
        } else if (command.matches()) {
            numbers = command.group(1);
        } else {
            return Optional.empty();
        }
        BigDecimal sum = BigDecimal.ZERO;
        int count = 0;
        Matcher number = NUMBER.matcher(numbers);
        while (number.find()) {
            sum = sum.add(new BigDecimal(number.group()));
            count++;
        }
        return count == 0 ? Optional.empty() : Optional.of(sum.stripTrailingZeros().toPlainString());
    }

    /** Hashed bag of words (weight 1) plus character trigrams (weight 0.5), signed, L2-normalised. */
    /**
     * Share of every mock vector that points in one fixed direction. A bare lexical hash gives related
     * texts a cosine of about 0.2 to 0.4 and unrelated ones about 0, far below what real embedding
     * models return (roughly 0.3 for unrelated, 0.6 and up for related), so the fit scale downstream
     * would read every mock match as 0. Mixing in a shared component lifts cosine to about
     * {@code 0.4 + 0.6 * lexical}, the range of a real model, while keeping the lexical ranking.
     */
    static final double SHARED_SHARE = 0.4;

    static float[] embed(String text, int dimensions) {
        float[] vector = new float[dimensions];
        Matcher words = WORD.matcher(text.toLowerCase(Locale.ROOT));
        boolean any = false;
        while (words.find()) {
            any = true;
            String word = words.group();
            add(vector, "w:" + word, 1.0f);
            String padded = "#" + word + "#";
            for (int i = 0; i + 3 <= padded.length(); i++) {
                add(vector, "t:" + padded.substring(i, i + 3), 0.5f);
            }
        }
        if (!any) {
            return vector;
        }
        float[] lexical = VectorFitter.normalize(vector);
        float[] shared = sharedDirection(dimensions);
        double lexicalWeight = Math.sqrt(1 - SHARED_SHARE);
        double sharedWeight = Math.sqrt(SHARED_SHARE);
        for (int i = 0; i < dimensions; i++) {
            lexical[i] = (float) (lexicalWeight * lexical[i] + sharedWeight * shared[i]);
        }
        return VectorFitter.normalize(lexical);
    }

    /** A fixed unit vector, the same for every text and every JVM. */
    private static float[] sharedDirection(int dimensions) {
        float[] direction = new float[dimensions];
        for (int i = 0; i < dimensions; i++) {
            direction[i] = (fnv1a64("shared:" + i) & 1L) == 0 ? 1f : -1f;
        }
        return VectorFitter.normalize(direction);
    }

    private static void add(float[] vector, String feature, float weight) {
        long hash = fnv1a64(feature);
        int index = (int) Long.remainderUnsigned(hash >>> 1, vector.length);
        vector[index] += (hash & 1L) == 0 ? weight : -weight;
    }

    /** FNV-1a: tiny, stable across JVMs and versions, well distributed for short strings. */
    static long fnv1a64(String text) {
        long hash = 0xcbf29ce484222325L;
        for (byte b : text.getBytes(StandardCharsets.UTF_8)) {
            hash ^= b & 0xff;
            hash *= 0x100000001b3L;
        }
        return hash;
    }

    private static String abbreviate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }
}
