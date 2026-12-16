package com.jobradar.matching;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads a producer's contract fixture: the JSON its own tests prove its endpoint really returns
 * ({@code services/<producer>/src/test/resources/contracts}). Tests run from this module's directory,
 * so the producer's module is a sibling. When the producer changes its shape, its own contract test
 * makes it update the fixture, and this module's tests then show whether matching still reads it.
 */
public final class ContractFixtures {

    private ContractFixtures() {}

    public static String read(String producer, String name) {
        return read(Path.of("..", producer, "src", "test", "resources", "contracts", name));
    }

    /** The ranker is a Python project: its fixtures live in {@code services/ranker-service/tests/contracts}. */
    public static String ranker(String name) {
        return read(Path.of("..", "ranker-service", "tests", "contracts", name));
    }

    /** One of matching's own fixtures (the ones its consumers read). */
    public static String own(String name) {
        return read(Path.of("src", "test", "resources", "contracts", name));
    }

    private static String read(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Missing contract fixture " + path.toAbsolutePath().normalize(), e);
        }
    }
}
