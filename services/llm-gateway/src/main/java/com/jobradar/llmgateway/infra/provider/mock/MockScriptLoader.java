package com.jobradar.llmgateway.infra.provider.mock;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads mock rules from a YAML file shaped like:
 *
 * <pre>
 * rules:
 *   - when: "(?i)\\bhello\\b"
 *     reply: "Hi! I am the offline mock model."
 *   - when: "(?i)find .*jobs"
 *     tool-call:
 *       name: search_postings
 *       arguments: {query: "java backend"}
 * </pre>
 */
public final class MockScriptLoader {

    private static final Logger log = LoggerFactory.getLogger(MockScriptLoader.class);

    private MockScriptLoader() {}

    public static List<MockRule> load(ResourceLoader loader, String location, JsonMapper json) {
        if (location == null || location.isBlank()) {
            return List.of();
        }
        Resource resource = loader.getResource(location);
        if (!resource.exists()) {
            log.info("No mock script at {}; the mock provider will echo", location);
            return List.of();
        }
        try (InputStream in = resource.getInputStream()) {
            Object root = new Yaml(new SafeConstructor(new LoaderOptions())).load(in);
            if (!(root instanceof Map<?, ?> map) || !(map.get("rules") instanceof List<?> rules)) {
                return List.of();
            }
            List<MockRule> parsed = new ArrayList<>();
            for (Object item : rules) {
                if (item instanceof Map<?, ?> rule) {
                    Object toolCall = rule.containsKey("tool-call") ? rule.get("tool-call") : rule.get("toolCall");
                    String toolName = null;
                    Object arguments = null;
                    if (toolCall instanceof Map<?, ?> call) {
                        toolName = String.valueOf(call.get("name"));
                        arguments = call.get("arguments");
                    }
                    parsed.add(rule(String.valueOf(rule.get("when")),
                            rule.get("reply") == null ? null : String.valueOf(rule.get("reply")), toolName, arguments, json));
                }
            }
            return parsed;
        } catch (IOException e) {
            throw new IllegalStateException("Could not read the mock script " + location, e);
        }
    }

    public static MockRule rule(String when, String reply, String toolName, Object arguments, JsonMapper json) {
        JsonNode args = arguments == null ? null : json.valueToTree(arguments);
        return new MockRule(Pattern.compile(when), reply, toolName, args);
    }
}
