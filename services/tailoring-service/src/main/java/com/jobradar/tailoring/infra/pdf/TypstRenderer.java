package com.jobradar.tailoring.infra.pdf;

import com.jobradar.tailoring.application.port.PdfRenderer;
import com.jobradar.tailoring.application.port.RenderedPdf;
import com.jobradar.tailoring.domain.cv.CvDocument;
import com.jobradar.tailoring.domain.cv.CvDocument.Contact;
import com.jobradar.tailoring.domain.cv.CvDocument.EntriesSection;
import com.jobradar.tailoring.domain.cv.CvDocument.Entry;
import com.jobradar.tailoring.domain.cv.CvDocument.LinesSection;
import com.jobradar.tailoring.domain.cv.CvDocument.SkillsSection;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import tools.jackson.databind.json.JsonMapper;

/**
 * Renders with the Typst CLI (ported from v1): writes the static template and the document as
 * {@code cv.json} into a fresh temporary directory and runs {@code typst compile}.
 *
 * <p>The template never changes per CV and reads its content as JSON strings, which Typst prints
 * literally, so bullet text cannot inject Typst markup or code. {@code --root} confines the
 * template's file access to the temporary directory, which is deleted afterwards because it holds
 * personal data.
 */
public class TypstRenderer implements PdfRenderer {

    public static final String NAME = "typst";
    static final String TEMPLATE = "/typst/cv.typ";

    private final Path binary;
    private final Duration timeout;
    // Own mapper: the template needs every field present, nulls included, whatever the app's defaults.
    private final JsonMapper json = JsonMapper.builder().build();

    public TypstRenderer(Path binary, Duration timeout) {
        this.binary = binary;
        this.timeout = timeout;
    }

    @Override
    public RenderedPdf render(CvDocument document) {
        Path dir = null;
        try {
            dir = Files.createTempDirectory("jobradar-cv");
            try (InputStream template = TypstRenderer.class.getResourceAsStream(TEMPLATE)) {
                if (template == null) {
                    throw new IllegalStateException("Typst template " + TEMPLATE + " is missing from the classpath");
                }
                Files.copy(template, dir.resolve("cv.typ"));
            }
            Files.writeString(dir.resolve("cv.json"), json.writeValueAsString(TypstDocument.of(document)),
                    StandardCharsets.UTF_8);

            // Output goes to a file, not a pipe: reading a pipe would block until Typst exits and make the
            // timeout useless, and an unread pipe can fill up and stall Typst.
            Path log = dir.resolve("typst.log");
            Process process = new ProcessBuilder(binary.toString(), "compile", "--root", dir.toString(), "cv.typ",
                    "cv.pdf")
                    .directory(dir.toFile())
                    .redirectErrorStream(true)
                    .redirectOutput(log.toFile())
                    .start();
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new IllegalStateException("Typst did not finish within " + timeout.toSeconds() + " s");
            }
            if (process.exitValue() != 0) {
                throw new IllegalStateException("Typst failed: " + Files.readString(log, StandardCharsets.UTF_8).strip());
            }
            byte[] bytes = Files.readAllBytes(dir.resolve("cv.pdf"));
            return new RenderedPdf(bytes, pages(bytes), NAME);
        } catch (IOException e) {
            throw new UncheckedIOException("could not run Typst (" + binary + ")", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while rendering", e);
        } finally {
            deleteQuietly(dir);
        }
    }

    static int pages(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return document.getNumberOfPages();
        }
    }

    private static void deleteQuietly(Path dir) {
        if (dir == null) {
            return;
        }
        try (Stream<Path> files = Files.walk(dir)) {
            files.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        } catch (IOException ignored) {
            // Best effort: the operating system clears the temporary directory eventually.
        }
    }

    /** The JSON the template reads; field names are the template's. */
    record TypstDocument(String name, String headline, List<Contact> contacts, List<TypstSection> sections) {

        static TypstDocument of(CvDocument document) {
            return new TypstDocument(document.name() == null ? "" : document.name(), document.headline(),
                    document.contacts(), document.sections().stream().map(TypstSection::of).toList());
        }
    }

    record TypstSection(String title, String kind, List<Entry> entries, List<String> rows, List<String> lines) {

        static TypstSection of(CvDocument.CvSection section) {
            return switch (section) {
                case EntriesSection s -> new TypstSection(s.title(), "entries", s.entries(), List.of(), List.of());
                case SkillsSection s -> new TypstSection(s.title(), "skills", List.of(), s.rows(), List.of());
                case LinesSection s -> new TypstSection(s.title(), "lines", List.of(), List.of(), s.lines());
            };
        }
    }
}
