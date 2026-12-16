package com.jobradar.agent.application.prompt;

import com.jobradar.agent.application.port.LlmClient;
import com.jobradar.agent.application.port.LlmException;
import com.jobradar.agent.application.port.LlmRequest;
import com.jobradar.agent.application.port.LlmResponse;
import com.jobradar.agent.application.tool.JsonSchemaValidator;
import com.jobradar.agent.domain.chat.ChatMessage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Narrow task prompts that return JSON (email draft, interview prep). The gateway asks the provider for
 * schema-shaped output; the answer is still validated here, because not every provider enforces the
 * schema. A failing answer is retried once with the errors appended; a second failure is the caller's
 * to degrade.
 */
public final class TaskPrompter {

    private final LlmClient llm;
    private final PromptLibrary prompts;
    private final JsonSchemaValidator validator;
    private final JsonMapper json;
    private final String profile;

    public TaskPrompter(LlmClient llm, PromptLibrary prompts, JsonSchemaValidator validator, JsonMapper json,
            String profile) {
        this.llm = llm;
        this.prompts = prompts;
        this.validator = validator;
        this.json = json;
        this.profile = profile;
    }

    /** The validated JSON answer and what the call cost. */
    public record Answer(JsonNode value, LlmResponse.Usage usage, String model) {}

    public Answer completeJson(String promptVersion, Map<String, String> values, String schemaName, JsonNode schema,
            UUID userId, String purpose) {
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(ChatMessage.system(prompts.render(promptVersion, values)));
        messages.add(ChatMessage.user("Answer with the JSON object only."));
        ObjectNode format = json.createObjectNode();
        format.put("type", "json_schema");
        format.put("name", schemaName);
        format.set("schema", schema);
        String lastProblem = null;
        for (int attempt = 1; attempt <= 2; attempt++) {
            LlmResponse response = llm.complete(new LlmRequest(profile, userId, purpose, messages, List.of(), format,
                    0.2, 1200));
            String content = response.message() == null ? "" : response.message().content();
            try {
                JsonNode value = json.readTree(stripFences(content));
                List<String> errors = validator.validate(schema, value);
                if (errors.isEmpty()) {
                    return new Answer(value, response.usage(), response.model());
                }
                lastProblem = String.join("; ", errors);
            } catch (JacksonException e) {
                lastProblem = "the answer is not valid JSON";
            }
            messages.add(ChatMessage.assistant(content, List.of()));
            messages.add(ChatMessage.user("That answer was rejected: " + lastProblem
                    + ". Reply again with only a JSON object that satisfies the schema."));
        }
        throw new LlmException(502, "invalid-model-output", "the model's answer failed validation twice: " + lastProblem);
    }

    /** Some models wrap JSON in a Markdown code fence even when asked not to. */
    static String stripFences(String content) {
        String text = content == null ? "" : content.strip();
        if (text.startsWith("```")) {
            int firstNewline = text.indexOf('\n');
            int closing = text.lastIndexOf("```");
            if (firstNewline > 0 && closing > firstNewline) {
                return text.substring(firstNewline + 1, closing).strip();
            }
        }
        return text;
    }
}
