package com.jobradar.agent.application.prompt;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.agent.application.tool.JsonSchemaValidator;
import com.jobradar.agent.application.tool.Schemas;
import com.jobradar.agent.testing.ScriptedLlmClient;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class TaskPrompterTest {

    private static final JsonNode SCHEMA = Schemas.parse("""
            {"type": "object", "required": ["topics"],
             "properties": {"topics": {"type": "array", "minItems": 1,
               "items": {"type": "object", "required": ["topic", "questions"]}}}}""");

    private final ScriptedLlmClient llm = new ScriptedLlmClient();
    private final TaskPrompter prompter = new TaskPrompter(llm, new PromptLibrary(), new JsonSchemaValidator(),
            JsonMapper.builder().build(), "cheap");

    private TaskPrompter.Answer ask() {
        return prompter.completeJson(PromptLibrary.INTERVIEW_PREP, Map.of("facts", "- [b1] Built APIs", "posting", "p"),
                "interview_prep", SCHEMA, UUID.randomUUID(), "interview-prep");
    }

    @Test
    void asksForSchemaShapedJsonOnTheConfiguredProfile() {
        llm.task("{\"topics\": [{\"topic\": \"REST\", \"questions\": [\"Why REST?\"]}]}");

        TaskPrompter.Answer answer = ask();

        assertThat(answer.value().path("topics").get(0).path("topic").asString()).isEqualTo("REST");
        var request = llm.taskRequests.getFirst();
        assertThat(request.profile()).isEqualTo("cheap");
        assertThat(request.tools()).isEmpty();
        assertThat(request.responseFormat().path("type").asString()).isEqualTo("json_schema");
        assertThat(request.responseFormat().path("schema")).isEqualTo(SCHEMA);
    }

    @Test
    void acceptsJsonInsideACodeFence() {
        llm.task("```json\n{\"topics\": [{\"topic\": \"SQL\", \"questions\": []}]}\n```");

        assertThat(ask().value().path("topics").get(0).path("topic").asString()).isEqualTo("SQL");
    }

    @Test
    void retriesOnceWithTheValidationErrors() {
        llm.task("{\"topics\": []}").task("{\"topics\": [{\"topic\": \"Java\", \"questions\": []}]}");

        TaskPrompter.Answer answer = ask();

        assertThat(answer.value().path("topics").get(0).path("topic").asString()).isEqualTo("Java");
        assertThat(llm.taskRequests.get(1).messages().getLast().content())
                .contains("$.topics: must have at least 1 items");
    }

    @Test
    void stripsOnlyFences() {
        assertThat(TaskPrompter.stripFences("  {\"a\":1}  ")).isEqualTo("{\"a\":1}");
        assertThat(TaskPrompter.stripFences(null)).isEmpty();
    }
}
