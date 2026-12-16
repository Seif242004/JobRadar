package com.jobradar.agent.application.prompt;

import com.jobradar.agent.domain.prompt.PromptTemplate;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Prompts are versioned resource files ({@code prompts/agent-system.v1.st}). A version is never edited
 * once it has run in production: a change is a new file, and the version used is stored on every
 * {@code agent_run}, so any answer can be traced to the exact prompt that produced it.
 */
public final class PromptLibrary {

    public static final String AGENT_SYSTEM = "agent-system.v1";
    public static final String CV_BUILDER = "cv-builder.v1";
    public static final String EMAIL_DRAFT = "email-draft.v1";
    public static final String INTERVIEW_PREP = "interview-prep.v1";

    private final String basePath;
    private final Map<String, PromptTemplate> cache = new ConcurrentHashMap<>();

    public PromptLibrary() {
        this("prompts/");
    }

    PromptLibrary(String basePath) {
        this.basePath = basePath;
    }

    /** The compiled template; fails fast on a missing file or a syntax error. */
    public PromptTemplate get(String version) {
        return cache.computeIfAbsent(version, this::load);
    }

    public String render(String version, Map<String, String> values) {
        return get(version).render(values);
    }

    private PromptTemplate load(String version) {
        String path = basePath + version + ".st";
        try (InputStream in = PromptLibrary.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("prompt file " + path + " is missing");
            }
            return PromptTemplate.compile(version, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read prompt " + path, e);
        }
    }
}
