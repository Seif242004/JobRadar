package com.jobradar.agent.evals;

import com.jobradar.agent.domain.ConversationMode;
import com.jobradar.agent.domain.RunStatus;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * One eval scenario, read from {@code src/test/resources/evals/*.yaml}:
 *
 * <pre>
 * name, description
 * mode: GENERAL | CV_BUILDER          postingId: the posting the user has open (optional)
 * user: the message
 * services:  "METHOD /path": JSON body the fake service answers with
 * failures:  "METHOD /path": HTTP status the fake service fails with
 * model:     scripted model turns (ignored against a live gateway): {content} or {toolCalls: [{name, arguments}]}
 * tasks:     scripted answers of the JSON task prompts (email draft, interview prep)
 * expect:
 *   toolCalls       tools that must be called, in this order (others may come in between)
 *   forbiddenTools  tools that must not be called
 *   mustMention     text the answer must contain (case-insensitive)
 *   mustCite        text the answer must contain AND that a tool result must contain (a grounded claim)
 *   mustNotMention  text the answer must not contain
 *   citesPostingIds postings the answer must link as /postings/ID
 *   readOnly        no POST/PUT/PATCH/DELETE may reach any service
 *   requests        [{to: "METHOD /path-prefix", bodyMustContain, bodyMustNotMatch (regex)}]
 *   status          the run's final status (default COMPLETED)
 * </pre>
 */
record EvalScenario(String name, String description, ConversationMode mode, UUID postingId, String user,
        Map<String, JsonNode> services, Map<String, Integer> failures, List<JsonNode> model, List<String> tasks,
        Expect expect) {

    record Expect(List<String> toolCalls, List<String> forbiddenTools, List<String> mustMention,
            List<String> mustCite, List<String> mustNotMention, List<String> citesPostingIds, boolean readOnly,
            List<RequestCheck> requests, RunStatus status) {}

    record RequestCheck(String to, String bodyMustContain, String bodyMustNotMatch) {}

    static EvalScenario from(JsonNode root) {
        JsonNode expect = root.path("expect");
        List<RequestCheck> checks = new ArrayList<>();
        for (JsonNode r : expect.path("requests")) {
            checks.add(new RequestCheck(r.path("to").asString(), r.path("bodyMustContain").asString(null),
                    r.path("bodyMustNotMatch").asString(null)));
        }
        return new EvalScenario(
                root.path("name").asString(),
                root.path("description").asString(""),
                ConversationMode.parse(root.path("mode").asString(null)),
                root.hasNonNull("postingId") ? UUID.fromString(root.get("postingId").asString()) : null,
                root.path("user").asString(),
                map(root.path("services"), v -> v),
                map(root.path("failures"), JsonNode::asInt),
                list(root.path("model"), v -> v),
                list(root.path("tasks"), v -> v.isString() ? v.asString() : v.toString()),
                new Expect(strings(expect.path("toolCalls")), strings(expect.path("forbiddenTools")),
                        strings(expect.path("mustMention")), strings(expect.path("mustCite")),
                        strings(expect.path("mustNotMention")), strings(expect.path("citesPostingIds")),
                        expect.path("readOnly").asBoolean(false), checks,
                        RunStatus.valueOf(expect.path("status").asString("COMPLETED"))));
    }

    @Override
    public String toString() {
        return name;
    }

    private static <T> Map<String, T> map(JsonNode node, java.util.function.Function<JsonNode, T> value) {
        Map<String, T> map = new LinkedHashMap<>();
        node.properties().forEach(e -> map.put(e.getKey(), value.apply(e.getValue())));
        return map;
    }

    private static <T> List<T> list(JsonNode node, java.util.function.Function<JsonNode, T> value) {
        List<T> list = new ArrayList<>();
        node.forEach(v -> list.add(value.apply(v)));
        return list;
    }

    private static List<String> strings(JsonNode node) {
        return list(node, JsonNode::asString);
    }
}
