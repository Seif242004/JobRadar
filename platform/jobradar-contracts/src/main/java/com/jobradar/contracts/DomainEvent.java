package com.jobradar.contracts;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * A fact that happened in one service and that other services may react to.
 *
 * <p>Every event names its Kafka topic and the partition key, so the outbox externalizer and the
 * consumers agree on routing without a lookup table.
 */
public interface DomainEvent {

    /** Event type, for example {@code posting.ingested}; consumers dispatch on it. */
    @JsonIgnore
    String type();

    /** Kafka topic, one of {@link Topics}. */
    @JsonIgnore
    String topic();

    /** Partition key: the aggregate whose events must stay in order. */
    @JsonIgnore
    String key();

    /** Schema version of the payload; bumped only for incompatible changes. */
    @JsonIgnore
    default int version() {
        return 1;
    }
}
