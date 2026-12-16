package com.jobradar.ingestion.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Which fields of a posting changed in a way consumers care about. Bookkeeping (last seen, missed
 * runs) and the publication time are not material: re-reading an unchanged board must not flood
 * {@code posting.updated}.
 */
public final class MaterialChanges {

    private record Field(String name, Function<Posting, Object> value) {}

    private static final List<Field> FIELDS = List.of(
            new Field("title", Posting::title),
            new Field("companyName", Posting::companyName),
            new Field("location", Posting::location),
            new Field("remotePolicy", Posting::remotePolicy),
            new Field("level", Posting::level),
            new Field("jobType", Posting::jobType),
            new Field("description", p -> p.description() == null ? null : p.description().strip()),
            new Field("applyUrl", Posting::applyUrl),
            new Field("applyChannel", Posting::applyChannel),
            new Field("applyEmail", Posting::applyEmail),
            new Field("deadline", Posting::deadline),
            new Field("closedAt", p -> p.closedAt() == null ? "open" : "closed"));

    private MaterialChanges() {}

    /** Names of the material fields that differ, in a stable order; empty when nothing material changed. */
    public static List<String> between(Posting before, Posting after) {
        List<String> changed = new ArrayList<>();
        for (Field field : FIELDS) {
            if (!Objects.equals(field.value().apply(before), field.value().apply(after))) {
                changed.add(field.name());
            }
        }
        return changed;
    }
}
