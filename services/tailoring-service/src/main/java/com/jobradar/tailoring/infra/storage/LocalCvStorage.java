package com.jobradar.tailoring.infra.storage;

import com.jobradar.tailoring.application.port.CvStorage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * PDFs on the local filesystem, for a laptop without MinIO and for tests. Keys map to paths under
 * the base directory; a key that would resolve outside it (".." segments) is rejected.
 */
public class LocalCvStorage implements CvStorage {

    private final Path base;

    public LocalCvStorage(Path base) {
        this.base = base.toAbsolutePath().normalize();
    }

    @Override
    public void put(String key, byte[] pdf) {
        Path target = resolve(key);
        try {
            Files.createDirectories(target.getParent());
            // Write then rename, so a reader never sees half a PDF.
            Path temp = Files.createTempFile(target.getParent(), ".upload-", ".tmp");
            Files.write(temp, pdf);
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new StorageException("could not write " + key, e);
        }
    }

    @Override
    public Optional<InputStream> open(String key) {
        try {
            return Optional.of(Files.newInputStream(resolve(key)));
        } catch (NoSuchFileException e) {
            return Optional.empty();
        } catch (IOException e) {
            throw new StorageException("could not read " + key, e);
        }
    }

    @Override
    public int deletePrefix(String prefix) {
        Path dir = resolve(prefix);
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            List<Path> paths = walk.sorted(Comparator.reverseOrder()).toList();
            int files = 0;
            for (Path path : paths) {
                if (Files.isRegularFile(path)) {
                    files++;
                }
                Files.deleteIfExists(path);
            }
            return files;
        } catch (IOException | UncheckedIOException e) {
            throw new StorageException("could not delete " + prefix, e);
        }
    }

    private Path resolve(String key) {
        Path path = base.resolve(key).normalize();
        if (!path.startsWith(base) || path.equals(base)) {
            throw new IllegalArgumentException("storage key escapes the base directory: " + key);
        }
        return path;
    }
}
