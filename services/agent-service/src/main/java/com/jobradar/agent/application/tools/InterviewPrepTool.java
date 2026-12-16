package com.jobradar.agent.application.tools;

import com.jobradar.agent.application.port.IngestionApi;
import com.jobradar.agent.application.port.ProfileApi;
import com.jobradar.agent.application.prompt.PromptLibrary;
import com.jobradar.agent.application.prompt.TaskPrompter;
import com.jobradar.agent.application.tool.Args;
import com.jobradar.agent.application.tool.Schemas;
import com.jobradar.agent.application.tool.Tool;
import com.jobradar.agent.application.tool.ToolContext;
import com.jobradar.agent.application.tool.ToolResult;
import com.jobradar.agent.domain.ToolRisk;
import com.jobradar.agent.domain.chat.ToolResultEnvelope;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Interview preparation for one posting: likely topics and questions from the posting, and which of the
 * user's own bullets answer them. Story references are checked against the profile; an ID the model
 * made up is dropped rather than shown as evidence.
 */
final class InterviewPrepTool implements Tool {

    static final JsonNode OUTPUT_SCHEMA = Schemas.parse("""
            {"type": "object", "required": ["topics"],
             "properties": {
               "topics": {"type": "array", "minItems": 1, "maxItems": 8,
                 "items": {"type": "object", "required": ["topic", "questions"],
                   "properties": {
                     "topic": {"type": "string", "maxLength": 120},
                     "why": {"type": "string", "maxLength": 300},
                     "questions": {"type": "array", "maxItems": 5, "items": {"type": "string", "maxLength": 300}},
                     "evidence": {"type": "array", "maxItems": 4, "items": {"type": "string"}}}}},
               "questionsToAsk": {"type": "array", "maxItems": 5, "items": {"type": "string", "maxLength": 300}}}}
            """);

    private static final JsonNode SCHEMA = Schemas.parse("""
            {"type": "object", "additionalProperties": false, "required": ["postingId"],
             "properties": {"postingId": {"type": "string", "format": "uuid"}}}
            """);

    private final ProfileApi profile;
    private final IngestionApi ingestion;
    private final TaskPrompter prompter;

    InterviewPrepTool(ProfileApi profile, IngestionApi ingestion, TaskPrompter prompter) {
        this.profile = profile;
        this.ingestion = ingestion;
        this.prompter = prompter;
    }

    @Override
    public String name() {
        return "interview_prep";
    }

    @Override
    public String description() {
        return "Prepare the user for an interview for one posting: likely topics and questions, the user's own "
                + "bullets that answer them, and questions to ask the interviewer.";
    }

    @Override
    public JsonNode parameters() {
        return SCHEMA;
    }

    @Override
    public ToolRisk risk() {
        return ToolRisk.READ;
    }

    @Override
    public ToolResult execute(JsonNode arguments, ToolContext context) {
        UUID postingId = Args.uuid(arguments, "postingId");
        JsonNode me = profile.me();
        JsonNode posting = ingestion.posting(postingId);
        Map<String, String> facts = ProfileFacts.from(me);
        String postingText = Json.text(posting, "title") + " at " + Json.text(posting, "companyName") + "\n"
                + Json.cut(Json.text(posting, "description"), 3000);
        TaskPrompter.Answer answer = prompter.completeJson(PromptLibrary.INTERVIEW_PREP, Map.of(
                        "facts", ProfileFacts.render(facts),
                        "posting", ToolResultEnvelope.wrap("posting", postingText)),
                "interview_prep", OUTPUT_SCHEMA, context.userId(), "interview-prep");

        ObjectNode data = Json.object();
        data.put("postingId", postingId.toString());
        data.put("title", Json.text(posting, "title"));
        data.put("companyName", Json.text(posting, "companyName"));
        ArrayNode topics = data.putArray("topics");
        for (JsonNode t : answer.value().path("topics")) {
            ObjectNode topic = Json.pick(t, "topic", "why", "questions");
            ArrayNode evidence = topic.putArray("evidence");
            for (JsonNode id : t.path("evidence")) {
                if (facts.containsKey(id.asString())) {
                    ObjectNode e = evidence.addObject();
                    e.put("factId", id.asString());
                    e.put("text", facts.get(id.asString()));
                }
            }
            topics.add(topic);
        }
        data.set("questionsToAsk", answer.value().path("questionsToAsk").isArray()
                ? answer.value().get("questionsToAsk") : Json.array());
        return ToolResult.ok(topics.size() + " topics to prepare", data);
    }
}
