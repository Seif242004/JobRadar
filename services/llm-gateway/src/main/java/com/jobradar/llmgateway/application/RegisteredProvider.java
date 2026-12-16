package com.jobradar.llmgateway.application;

import com.jobradar.llmgateway.application.port.ChatProvider;
import com.jobradar.llmgateway.application.port.EmbeddingProvider;
import com.jobradar.llmgateway.domain.Capability;
import com.jobradar.llmgateway.domain.ModelSpec;
import java.util.List;
import java.util.Optional;

/**
 * A configured provider: its adapters, its models and whether it may be called. A provider without a key
 * (or without a base URL, for local servers) is registered but disabled, so one configuration file works
 * on a laptop with only Ollama and in production with five keys.
 *
 * @param chat       null when the protocol has no chat endpoint
 * @param embeddings null when the protocol has no embedding endpoint
 */
public record RegisteredProvider(String id, String protocol, boolean enabled, String disabledReason,
        ChatProvider chat, EmbeddingProvider embeddings, List<ModelSpec> models) {

    public RegisteredProvider {
        models = List.copyOf(models);
    }

    public Optional<ModelSpec> model(String nameOrAlias) {
        return models.stream().filter(m -> m.answersTo(nameOrAlias)).findFirst();
    }

    /** True when both the model and the adapter's protocol support the capability. */
    public boolean supports(ModelSpec model, Capability capability) {
        if (!model.supports(capability)) {
            return false;
        }
        return switch (capability) {
            case EMBEDDING -> embeddings != null;
            default -> chat != null && chat.capabilities().supports(capability);
        };
    }
}
