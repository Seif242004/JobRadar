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
import com.jobradar.agent.domain.EmailTraceability;
import com.jobradar.agent.domain.EmailTraceability.Checked;
import com.jobradar.agent.domain.EmailTraceability.Kind;
import com.jobradar.agent.domain.EmailTraceability.Sentence;
import com.jobradar.agent.domain.ToolRisk;
import com.jobradar.agent.domain.chat.ToolResultEnvelope;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Drafts an application email from the user's profile facts. It returns a draft and nothing else:
 * there is no send tool. Every sentence is checked by {@link EmailTraceability}; a sentence that does
 * not trace back to the profile is marked {@code [CHECK: …]} in the body and listed, so the user sees
 * exactly what to verify.
 */
final class DraftApplicationEmailTool implements Tool {

    static final JsonNode OUTPUT_SCHEMA = Schemas.parse("""
            {"type": "object", "required": ["subject", "sentences"],
             "properties": {
               "subject": {"type": "string", "minLength": 3, "maxLength": 150},
               "sentences": {"type": "array", "minItems": 2, "maxItems": 20,
                 "items": {"type": "object", "required": ["text", "kind"],
                   "properties": {
                     "text": {"type": "string", "minLength": 1, "maxLength": 400},
                     "kind": {"type": "string", "enum": ["claim", "courtesy"]},
                     "factIds": {"type": "array", "items": {"type": "string"}}}}}}}
            """);

    private static final JsonNode SCHEMA = Schemas.parse("""
            {"type": "object", "additionalProperties": false, "required": ["postingId"],
             "properties": {
               "postingId": {"type": "string", "format": "uuid"},
               "tone": {"type": "string", "enum": ["formal", "friendly"]},
               "language": {"type": "string", "enum": ["en", "ar"]}}}
            """);

    private final ProfileApi profile;
    private final IngestionApi ingestion;
    private final TaskPrompter prompter;

    DraftApplicationEmailTool(ProfileApi profile, IngestionApi ingestion, TaskPrompter prompter) {
        this.profile = profile;
        this.ingestion = ingestion;
        this.prompter = prompter;
    }

    @Override
    public String name() {
        return "draft_application_email";
    }

    @Override
    public String description() {
        return "Draft an application email for one posting from the user's profile facts. Returns a draft only (it is "
                + "never sent); sentences that cannot be traced to the profile are marked for the user to check.";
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
                + Json.cut(Json.text(posting, "description"), 2500);
        TaskPrompter.Answer answer = prompter.completeJson(PromptLibrary.EMAIL_DRAFT, Map.of(
                        "fullName", nonNull(Json.text(me.path("header"), "fullName")),
                        "tone", Args.optionalString(arguments, "tone").orElse("formal"),
                        "language", Args.optionalString(arguments, "language").orElse("en"),
                        "facts", ProfileFacts.render(facts),
                        // The posting is third-party text: it goes in as delimited data, like any tool result.
                        "posting", ToolResultEnvelope.wrap("posting", postingText)),
                "application_email", OUTPUT_SCHEMA, context.userId(), "email-draft");

        List<Sentence> sentences = new ArrayList<>();
        for (JsonNode s : answer.value().path("sentences")) {
            List<String> ids = new ArrayList<>();
            s.path("factIds").forEach(id -> ids.add(id.asString()));
            Kind kind = "courtesy".equals(s.path("kind").asString()) ? Kind.COURTESY : Kind.CLAIM;
            sentences.add(new Sentence(s.path("text").asString().strip(), kind, ids));
        }
        List<Checked> checked = EmailTraceability.check(sentences, facts, postingText);
        return ToolResult.ok(summary(checked), view(postingId, posting, answer.value().path("subject").asString(), checked));
    }

    private static ObjectNode view(UUID postingId, JsonNode posting, String subject, List<Checked> checked) {
        ObjectNode data = Json.object();
        data.put("postingId", postingId.toString());
        if ("EMAIL".equals(Json.text(posting, "applyChannel")) && posting.hasNonNull("applyEmail")) {
            data.put("to", posting.get("applyEmail").asString());
        }
        data.put("subject", subject);
        StringBuilder body = new StringBuilder();
        ArrayNode list = data.putArray("sentences");
        int untraceable = 0;
        for (Checked c : checked) {
            body.append(c.text());
            if (!c.traceable()) {
                untraceable++;
                body.append(" [CHECK: ").append(c.issue()).append(']');
            }
            body.append(c.text().endsWith(",") ? "\n\n" : " ");
            ObjectNode s = list.addObject();
            s.put("text", c.text());
            s.put("traceable", c.traceable());
            ArrayNode ids = s.putArray("factIds");
            c.factIds().forEach(ids::add);
            if (c.issue() != null) {
                s.put("issue", c.issue());
            }
        }
        data.put("body", body.toString().strip());
        data.put("untraceable", untraceable);
        data.put("note", "Draft only. Nothing was sent; the user copies or edits it themselves.");
        return data;
    }

    private static String summary(List<Checked> checked) {
        long open = checked.stream().filter(c -> !c.traceable()).count();
        return open == 0 ? "draft ready, every sentence traced to your profile"
                : "draft ready, " + open + " sentence" + (open == 1 ? "" : "s") + " to check";
    }

    private static String nonNull(String value) {
        return value == null ? "" : value;
    }
}
