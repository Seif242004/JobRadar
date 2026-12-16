package com.jobradar.tailoring.infra.pdf;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;

/** Finds the Typst binary: an explicit path, or a bare name looked up on the PATH like a shell would. */
public final class TypstLocator {

    private TypstLocator() {}

    public static Optional<Path> locate(String configured, String pathVariable) {
        if (configured == null || configured.isBlank()) {
            return Optional.empty();
        }
        String name = configured.strip();
        try {
            if (name.contains("/") || name.contains(File.separator)) {
                return executable(Path.of(name));
            }
            if (pathVariable == null) {
                return Optional.empty();
            }
            for (String dir : pathVariable.split(File.pathSeparator)) {
                if (dir.isBlank()) {
                    continue;
                }
                Optional<Path> found = executable(Path.of(dir, name)).or(() -> executable(Path.of(dir, name + ".exe")));
                if (found.isPresent()) {
                    return found;
                }
            }
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    private static Optional<Path> executable(Path path) {
        return Files.isRegularFile(path) && Files.isExecutable(path) ? Optional.of(path) : Optional.empty();
    }
}
