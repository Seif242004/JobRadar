package com.jobradar.notification;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads a producer's contract fixture: the JSON its own tests prove its endpoint really returns
 * ({@code services/<producer>/src/test/resources/contracts}). Tests run from this module's directory,
 * so the producer's module is a sibling. When the producer changes its shape, its own contract test
 * makes it update the fixture, and this module's tests then show whether notification-service still reads it.
 */
public final class ContractFixtures {

    private ContractFixtures() {}

    public static String read(String producer, String name) {
        return read(Path.of("..", producer, "src", "test", "resources", "contracts", name));
    }

    private static String read(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Missing contract fixture " + path.toAbsolutePath().normalize(), e);
        }
    }
}
