package com.jobradar.llmgateway.application.port;

import com.jobradar.llmgateway.domain.Capability;
import java.util.EnumSet;
import java.util.Set;

/** What an adapter's wire protocol can carry. */
public record ProviderCapabilities(Set<Capability> supported) {

    public ProviderCapabilities {
        supported = supported.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(supported));
    }

    public static ProviderCapabilities of(Capability first, Capability... rest) {
        return new ProviderCapabilities(EnumSet.of(first, rest));
    }

    public boolean supports(Capability capability) {
        return supported.contains(capability);
    }
}
