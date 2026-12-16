package com.jobradar.tailoring.infra.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalCvStorageTest {

    @TempDir
    Path dir;

    @Test
    void storesReadsAndOverwritesByKey() throws Exception {
        LocalCvStorage storage = new LocalCvStorage(dir);
        storage.put("cv/u1/a.pdf", new byte[] {1, 2});
        storage.put("cv/u1/a.pdf", new byte[] {3});

        try (InputStream in = storage.open("cv/u1/a.pdf").orElseThrow()) {
            assertThat(in.readAllBytes()).containsExactly(3);
        }
        assertThat(dir.resolve("cv/u1/a.pdf")).exists();
        // No temporary files left behind by the write-then-rename.
        try (var files = Files.list(dir.resolve("cv/u1"))) {
            assertThat(files).hasSize(1);
        }
        assertThat(storage.open("cv/u1/missing.pdf")).isEmpty();
    }

    @Test
    void deletesEveryFileUnderAPrefixAndOnlyThose() {
        LocalCvStorage storage = new LocalCvStorage(dir);
        storage.put("cv/u1/a.pdf", new byte[] {1});
        storage.put("cv/u1/b.pdf", new byte[] {1});
        storage.put("cv/u2/c.pdf", new byte[] {1});

        assertThat(storage.deletePrefix("cv/u1/")).isEqualTo(2);

        assertThat(dir.resolve("cv/u1")).doesNotExist();
        assertThat(storage.open("cv/u2/c.pdf")).isPresent();
        assertThat(storage.deletePrefix("cv/nobody/")).isZero();
    }

    @Test
    void keysCannotEscapeTheBaseDirectory() {
        LocalCvStorage storage = new LocalCvStorage(dir.resolve("base"));
        assertThatThrownBy(() -> storage.put("../outside.pdf", new byte[] {1}))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> storage.deletePrefix("cv/../../")).isInstanceOf(IllegalArgumentException.class);
        assertThat(dir.resolve("outside.pdf")).doesNotExist();
    }
}
