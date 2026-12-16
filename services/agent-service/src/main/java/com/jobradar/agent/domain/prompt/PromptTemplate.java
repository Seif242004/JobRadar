package com.jobradar.agent.domain.prompt;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A very small template engine for the prompt files, so prompts stay readable text with no Java string
 * building. Syntax:
 *
 * <ul>
 *   <li>{@code {{name}}}: the value of {@code name};
 *   <li>{@code {{#if name}} … {{else}} … {{/if}}}: the first branch when {@code name} is present and not
 *       blank, otherwise the optional second one (blocks nest);
 *   <li>{@code {{! comment }}}: removed.
 * </ul>
 *
 * Rendering is strict, a variable the caller did not supply is an error rather than an empty string,
 * and single-pass: a value containing {@code {{…}}} (for example text from the user's profile) is
 * inserted literally and never evaluated.
 */
public final class PromptTemplate {

    private static final Pattern TAG = Pattern.compile("\\{\\{\\s*([#/!]?)\\s*([^}]*?)\\s*}}");

    private final String name;
    private final List<Node> nodes;

    private PromptTemplate(String name, List<Node> nodes) {
        this.name = name;
        this.nodes = nodes;
    }

    public static PromptTemplate compile(String name, String source) {
        Objects.requireNonNull(source, "source");
        Parser parser = new Parser(name, source);
        List<Node> nodes = parser.parseUntil(null);
        return new PromptTemplate(name, nodes);
    }

    public String name() {
        return name;
    }

    public String render(Map<String, String> values) {
        StringBuilder out = new StringBuilder();
        render(nodes, values, out);
        // Conditionals leave blank lines behind; three or more newlines collapse to one empty line.
        return out.toString().replaceAll("\\n{3,}", "\n\n").strip() + "\n";
    }

    private void render(List<Node> list, Map<String, String> values, StringBuilder out) {
        for (Node node : list) {
            switch (node) {
                case Text t -> out.append(t.text());
                case Var v -> {
                    if (!values.containsKey(v.name())) {
                        throw new IllegalArgumentException("prompt " + name + " needs a value for '" + v.name() + "'");
                    }
                    String value = values.get(v.name());
                    out.append(value == null ? "" : value);
                }
                case If i -> {
                    if (!values.containsKey(i.name())) {
                        throw new IllegalArgumentException("prompt " + name + " needs a value for '" + i.name() + "'");
                    }
                    String value = values.get(i.name());
                    render(value != null && !value.isBlank() ? i.then() : i.otherwise(), values, out);
                }
            }
        }
    }

    private sealed interface Node permits Text, Var, If {}

    private record Text(String text) implements Node {}

    private record Var(String name) implements Node {}

    private record If(String name, List<Node> then, List<Node> otherwise) implements Node {}

    /** Recursive descent over the tags; {@code else} and {@code /if} end the block being parsed. */
    private static final class Parser {

        private final String templateName;
        private final String source;
        private final Matcher matcher;
        private int position;
        private String lastTerminator;

        Parser(String templateName, String source) {
            this.templateName = templateName;
            this.source = source;
            this.matcher = TAG.matcher(source);
        }

        List<Node> parseUntil(String openBlock) {
            List<Node> nodes = new ArrayList<>();
            while (matcher.find(position)) {
                if (matcher.start() > position) {
                    nodes.add(new Text(source.substring(position, matcher.start())));
                }
                position = matcher.end();
                String sigil = matcher.group(1);
                String body = matcher.group(2);
                switch (sigil) {
                    case "!" -> { /* comment */ }
                    case "#" -> {
                        if (!body.startsWith("if ")) {
                            throw error("unknown block '" + body + "'");
                        }
                        String variable = identifier(body.substring(3).strip());
                        List<Node> then = parseUntil("if " + variable);
                        List<Node> otherwise = List.of();
                        if ("else".equals(lastTerminator)) {
                            otherwise = parseUntil("if " + variable);
                            if (!"/if".equals(lastTerminator)) {
                                throw error("{{#if " + variable + "}} has a second {{else}}");
                            }
                        }
                        nodes.add(new If(variable, then, otherwise));
                    }
                    case "/" -> {
                        if (!"if".equals(body)) {
                            throw error("unknown closing tag '" + body + "'");
                        }
                        if (openBlock == null) {
                            throw error("{{/if}} without an open {{#if}}");
                        }
                        lastTerminator = "/if";
                        return nodes;
                    }
                    default -> {
                        if ("else".equals(body)) {
                            if (openBlock == null) {
                                throw error("{{else}} outside a block");
                            }
                            lastTerminator = "else";
                            return nodes;
                        }
                        nodes.add(new Var(identifier(body)));
                    }
                }
            }
            if (openBlock != null) {
                throw error("{{#" + openBlock + "}} is never closed");
            }
            if (position < source.length()) {
                nodes.add(new Text(source.substring(position)));
            }
            position = source.length();
            return nodes;
        }

        private String identifier(String text) {
            if (!text.matches("[a-zA-Z][a-zA-Z0-9_.]*")) {
                throw error("'" + text + "' is not a variable name");
            }
            return text;
        }

        private IllegalArgumentException error(String message) {
            return new IllegalArgumentException("prompt " + templateName + ": " + message);
        }
    }
}
