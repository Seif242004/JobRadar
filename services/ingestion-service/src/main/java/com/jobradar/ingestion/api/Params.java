package com.jobradar.ingestion.api;

import com.jobradar.starter.web.ApiException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Locale;

/** Query parameter parsing with problem+json errors that name the parameter. */
final class Params {

    private Params() {}

    static <E extends Enum<E>> E enumValue(String name, String value, Class<E> type) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(type, value.strip().toUpperCase(Locale.ROOT).replace('-', '_'));
        } catch (IllegalArgumentException e) {
            throw invalid(name, "one of " + Arrays.toString(type.getEnumConstants()));
        }
    }

    /** An ISO instant ({@code 2026-11-11T09:00:00Z}) or a date ({@code 2026-11-11}, start of day UTC). */
    static Instant instant(String name, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value.strip());
        } catch (DateTimeParseException e) {
            try {
                return LocalDate.parse(value.strip()).atStartOfDay().toInstant(ZoneOffset.UTC);
            } catch (DateTimeParseException ignored) {
                throw invalid(name, "an ISO-8601 instant or date");
            }
        }
    }

    private static ApiException invalid(String name, String expected) {
        return ApiException.badRequest("invalid-parameter", "Invalid parameter", name + " must be " + expected);
    }
}
