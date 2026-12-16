package com.jobradar.llmgateway.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.Set;

/**
 * One entry of the model catalog.
 *
 * @param provider          the provider id this model is served by
 * @param id                the model id on the wire
 * @param alias             an optional short name usable in routes ({@code gpt-oss-20b} for
 *                          {@code openai/gpt-oss-20b}); null when none
 * @param capabilities      what the model can do
 * @param priceIn           USD per one million input tokens (0 for free and local models)
 * @param priceOut          USD per one million output tokens
 * @param context           context window in tokens, informational
 * @param dimensions        native embedding size, for embedding models
 * @param requestDimensions true when the API accepts a requested output size (Matryoshka models)
 * @param extraBody         provider-specific top-level fields merged into every request body for this
 *                          model, for example NVIDIA's {@code input_type} or {@code chat_template_kwargs}
 */
public record ModelSpec(String provider, String id, String alias, Set<Capability> capabilities, BigDecimal priceIn,
        BigDecimal priceOut, Integer context, Integer dimensions, boolean requestDimensions,
        Map<String, Object> extraBody) {

    private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000);

    public ModelSpec {
        capabilities = capabilities == null ? Set.of() : Set.copyOf(capabilities);
        priceIn = priceIn == null ? BigDecimal.ZERO : priceIn;
        priceOut = priceOut == null ? BigDecimal.ZERO : priceOut;
        extraBody = extraBody == null ? Map.of() : Map.copyOf(extraBody);
    }

    public ModelRef ref() {
        return new ModelRef(provider, id);
    }

    public boolean answersTo(String name) {
        return id.equals(name) || (alias != null && alias.equals(name));
    }

    public boolean supports(Capability capability) {
        return capabilities.contains(capability);
    }

    /** Free models (local, or providers' free tiers) stay usable after a budget is spent. */
    public boolean isFree() {
        return priceIn.signum() == 0 && priceOut.signum() == 0;
    }

    /** Cost of a call from the catalog prices, to the micro-dollar. */
    public BigDecimal cost(int inputTokens, int outputTokens) {
        BigDecimal in = priceIn.multiply(BigDecimal.valueOf(inputTokens));
        BigDecimal out = priceOut.multiply(BigDecimal.valueOf(outputTokens));
        return in.add(out).divide(MILLION, 6, RoundingMode.HALF_UP);
    }
}
