package com.jobradar.application.domain;

import com.jobradar.contracts.events.ApplyChannel;
import java.util.Optional;

/**
 * How an application will reach the employer: the channel and its target (an email address for
 * {@code EMAIL}, the apply URL otherwise). JobRadar only ever sends email; for every other channel the
 * target is a link the user opens to apply themselves.
 */
public record ApplyRoute(ApplyChannel channel, String target) {

    /**
     * The route for a posting, honouring the channel the caller asked for when the posting supports it.
     *
     * @return empty when {@code EMAIL} is asked for but the posting has no usable address
     */
    public static Optional<ApplyRoute> of(PostingFacts posting, ApplyChannel requested) {
        ApplyChannel channel = requested == null ? posting.applyChannel() : requested;
        if (channel == ApplyChannel.EMAIL) {
            Optional<String> address = MailTarget.parse(posting.applyEmail()).or(() -> MailTarget.parse(posting.applyUrl()));
            if (address.isEmpty()) {
                return requested == null
                        // The posting claims EMAIL but carries no address: fall back to its link.
                        ? Optional.of(new ApplyRoute(ApplyChannel.UNKNOWN, posting.applyUrl()))
                        : Optional.empty();
            }
            return Optional.of(new ApplyRoute(ApplyChannel.EMAIL, address.get()));
        }
        return Optional.of(new ApplyRoute(channel, posting.applyUrl()));
    }
}
