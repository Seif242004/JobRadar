package com.jobradar.tailoring.infra.pdf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.jobradar.tailoring.Fixtures;
import com.jobradar.tailoring.application.port.PdfRenderer;
import com.jobradar.tailoring.application.port.RenderedPdf;
import com.jobradar.tailoring.domain.cv.CvComposer;
import com.jobradar.tailoring.domain.cv.CvDocument;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

class TypstRendererTest {

    @TempDir
    Path dir;

    private final CvDocument document = CvComposer.compose(Fixtures.profile(),
            List.of(Fixtures.E1, Fixtures.P1, Fixtures.S1, Fixtures.AW), "Computer engineering student");

    @Test
    void theDocumentIsHandedToTheTemplateAsTypedSections() {
        String json = JsonMapper.builder().build().writeValueAsString(TypstRenderer.TypstDocument.of(document));

        assertThat(json).contains("\"name\":\"Jane Doe\"", "\"headline\":\"Computer engineering student\"",
                "\"kind\":\"entries\"", "\"kind\":\"skills\"", "\"kind\":\"lines\"",
                "Built Spring Boot REST APIs in Java backed by PostgreSQL");
    }

    @Test
    void theTemplateIsA4AndReadsEverySectionKind() throws IOException {
        try (InputStream in = TypstRenderer.class.getResourceAsStream(TypstRenderer.TEMPLATE)) {
            String template = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(template).contains("\"a4\"", "cv.json", "\"entries\"", "\"skills\"", "s.lines");
        }
    }

    @Test
    void aFailingBinaryIsAnErrorTheFallbackCanCatch() throws IOException {
        Path fake = dir.resolve("typst");
        Files.writeString(fake, "#!/bin/sh\necho 'error: unknown font' >&2\nexit 1\n");
        Files.setPosixFilePermissions(fake, PosixFilePermissions.fromString("rwxr-xr-x"));

        assertThatThrownBy(() -> new TypstRenderer(fake, Duration.ofSeconds(10)).render(document))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("unknown font");
    }

    @Test
    void aHangingBinaryIsStoppedAtTheTimeout() throws IOException {
        Path fake = dir.resolve("typst-hangs");
        Files.writeString(fake, "#!/bin/sh\nsleep 20\n");
        Files.setPosixFilePermissions(fake, PosixFilePermissions.fromString("rwxr-xr-x"));

        assertThatThrownBy(() -> new TypstRenderer(fake, Duration.ofMillis(300)).render(document))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("did not finish");
    }

    @Test
    void rendersOneA4PageWithTheRealTypstWhenInstalled() {
        Optional<Path> typst = TypstLocator.locate("typst", System.getenv("PATH"));
        assumeTrue(typst.isPresent(), "typst is not on the PATH");

        RenderedPdf pdf = new TypstRenderer(typst.get(), Duration.ofSeconds(30)).render(document);

        assertThat(pdf.renderer()).isEqualTo("typst");
        assertThat(pdf.pages()).isEqualTo(1);
        assertThat(new PdfBoxTextReader().text(pdf.bytes())).contains("Built Spring Boot REST APIs");
    }

    @Test
    void locatesAConfiguredPathOrAProgramOnThePath() throws IOException {
        Path bin = Files.createDirectories(dir.resolve("bin"));
        Path typst = bin.resolve("typst");
        Files.writeString(typst, "#!/bin/sh\n");
        Files.setPosixFilePermissions(typst, PosixFilePermissions.fromString("rwxr-xr-x"));
        Path notExecutable = Files.writeString(dir.resolve("plain"), "");

        assertThat(TypstLocator.locate("typst", "/nonexistent:" + bin)).contains(typst);
        assertThat(TypstLocator.locate(typst.toString(), null)).contains(typst);
        assertThat(TypstLocator.locate(notExecutable.toString(), null)).isEmpty();
        assertThat(TypstLocator.locate("typst", "/nonexistent")).isEmpty();
        assertThat(TypstLocator.locate("", bin.toString())).isEmpty();
        assertThat(TypstLocator.locate("typst", null)).isEmpty();
    }

    @Test
    void theFallbackRendererIsUsedOnlyWhenThePrimaryFails() {
        AtomicInteger fallbacks = new AtomicInteger();
        PdfRenderer fallback = d -> {
            fallbacks.incrementAndGet();
            return new RenderedPdf(new byte[0], 1, "pdfbox");
        };
        PdfRenderer working = d -> new RenderedPdf(new byte[0], 1, "typst");
        PdfRenderer broken = d -> {
            throw new IllegalStateException("Typst failed");
        };

        assertThat(new FallbackPdfRenderer(working, fallback).render(document).renderer()).isEqualTo("typst");
        assertThat(new FallbackPdfRenderer(broken, fallback).render(document).renderer()).isEqualTo("pdfbox");
        assertThat(fallbacks).hasValue(1);
    }
}
