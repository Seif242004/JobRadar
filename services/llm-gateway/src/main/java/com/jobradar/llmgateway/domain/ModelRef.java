package com.jobradar.llmgateway.domain;

import java.util.Objects;

/**
 * A {@code provider/model} reference as written in routes and pinned requests. Only the first slash
 * separates the two, because model ids often contain slashes themselves ({@code nvidia/openai/gpt-oss-20b}
 * is model {@code openai/gpt-oss-20b} at provider {@code nvidia}).
 */
public record ModelRef(String provider, String model) {

    public ModelRef {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(model, "model");
    }

    public static ModelRef parse(String ref) {
        if (ref == null) {
            throw new IllegalArgumentException("model reference is required");
        }
        String trimmed = ref.trim();
        int slash = trimmed.indexOf('/');
        if (slash <= 0 || slash == trimmed.length() - 1) {
            throw new IllegalArgumentException("'" + ref + "' is not a provider/model reference");
        }
        return new ModelRef(trimmed.substring(0, slash), trimmed.substring(slash + 1));
    }

    public static boolean looksLikeRef(String value) {
        return value != null && value.indexOf('/') > 0;
    }

    @Override
    public String toString() {
        return provider + "/" + model;
    }
}
