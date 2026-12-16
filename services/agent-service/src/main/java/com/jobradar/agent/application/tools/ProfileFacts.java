package com.jobradar.agent.application.tools;

import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/**
 * The user's profile flattened to ID → text, the vocabulary task prompts may cite: active bullets by
 * their own IDs, plus {@code headline} and {@code education-N} from the header.
 */
final class ProfileFacts {

    private ProfileFacts() {}

    static Map<String, String> from(JsonNode me) {
        Map<String, String> facts = new LinkedHashMap<>();
        JsonNode header = me.path("header");
        if (header.hasNonNull("headline")) {
            facts.put("headline", header.get("headline").asString());
        }
        int i = 1;
        for (JsonNode e : header.path("education")) {
            facts.put("education-" + i++, String.join(", ", text(e, "degree"), text(e, "school"),
                    text(e, "start") + "–" + text(e, "end"), text(e, "details")).replaceAll("(, )+$", ""));
        }
        for (JsonNode b : me.path("bullets")) {
            String status = b.path("status").asString("ACTIVE");
            if ("ACTIVE".equals(status) && b.hasNonNull("id")) {
                String group = text(b, "group");
                facts.put(b.get("id").asString(), (group.isEmpty() ? "" : group + ": ") + text(b, "text"));
            }
        }
        return facts;
    }

    /** One fact per line, as the prompt shows them. */
    static String render(Map<String, String> facts) {
        StringBuilder out = new StringBuilder();
        facts.forEach((id, text) -> out.append("- [").append(id).append("] ").append(text).append('\n'));
        return out.isEmpty() ? "(the profile has no facts yet)\n" : out.toString();
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? "" : value.asString();
    }
}
