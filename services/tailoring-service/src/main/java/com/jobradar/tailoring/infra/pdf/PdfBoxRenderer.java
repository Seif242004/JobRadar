package com.jobradar.tailoring.infra.pdf;

import com.jobradar.tailoring.application.port.PdfRenderer;
import com.jobradar.tailoring.application.port.RenderedPdf;
import com.jobradar.tailoring.domain.cv.CvDocument;
import com.jobradar.tailoring.domain.cv.CvDocument.Contact;
import com.jobradar.tailoring.domain.cv.CvDocument.EntriesSection;
import com.jobradar.tailoring.domain.cv.CvDocument.Entry;
import com.jobradar.tailoring.domain.cv.CvDocument.LinesSection;
import com.jobradar.tailoring.domain.cv.CvDocument.SkillsSection;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary;

/**
 * Pure-Java renderer: works in any JVM with no fonts or binaries installed, which is why it is the
 * default inside the container. The layout mirrors the Typst template and is built for applicant
 * tracking systems: one column, real text (no images), standard headings, the reading order of the
 * content stream equal to the visual order, and Helvetica, which every PDF reader has built in.
 *
 * <p>It prints only what the document holds; the only words it adds are the section headings.
 */
public class PdfBoxRenderer implements PdfRenderer {

    public static final String NAME = "pdfbox";

    static final PDRectangle PAGE = PDRectangle.A4;
    static final float MARGIN_X = 45f;
    static final float MARGIN_TOP = 38f;
    static final float MARGIN_BOTTOM = 34f;

    static final float NAME_SIZE = 18f;
    static final float CONTACT_SIZE = 9f;
    static final float BODY_SIZE = 10f;
    static final float HEADING_SIZE = 11f;
    static final float LEADING = 1.22f;
    static final float BULLET_INDENT = 6f;
    static final float BULLET_TEXT_INDENT = 16f;
    static final String CONTACT_SEPARATOR = "  |  ";
    static final String BULLET = "–";

    @Override
    public RenderedPdf render(CvDocument document) {
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Fonts fonts = new Fonts();
            PDDocumentInformation info = pdf.getDocumentInformation();
            info.setTitle(document.name() == null || document.name().isBlank() ? "CV" : document.name() + " - CV");
            info.setProducer("JobRadar");
            try (Writer writer = new Writer(pdf, fonts)) {
                header(writer, fonts, document);
                for (CvDocument.CvSection section : document.sections()) {
                    writer.heading(section.title().toUpperCase(Locale.ROOT));
                    switch (section) {
                        case EntriesSection s -> s.entries().forEach(e -> entry(writer, fonts, e));
                        case SkillsSection s -> s.rows().forEach(row -> writer.paragraph(skillRow(fonts, row),
                                MARGIN_X, BODY_SIZE));
                        case LinesSection s -> s.lines().forEach(line -> writer.paragraph(
                                List.of(new Run(line, fonts.regular)), MARGIN_X, BODY_SIZE));
                    }
                }
            }
            pdf.save(out);
            return new RenderedPdf(out.toByteArray(), pdf.getNumberOfPages(), NAME);
        } catch (IOException e) {
            throw new UncheckedIOException("could not render the CV with PDFBox", e);
        }
    }

    private static void header(Writer writer, Fonts fonts, CvDocument document) {
        String name = document.name() == null ? "" : document.name().toUpperCase(Locale.ROOT);
        if (!name.isBlank()) {
            writer.centered(List.of(new Run(name, fonts.bold)), NAME_SIZE);
        }
        if (!document.contacts().isEmpty()) {
            writer.contacts(document.contacts(), CONTACT_SIZE);
        }
        if (document.headline() != null && !document.headline().isBlank()) {
            writer.centered(List.of(new Run(document.headline(), fonts.regular)), BODY_SIZE);
        }
    }

    private static void entry(Writer writer, Fonts fonts, Entry entry) {
        writer.titleWithDates(entry.title(), entry.dates(), BODY_SIZE);
        if (entry.subtitle() != null && !entry.subtitle().isBlank()) {
            writer.paragraph(List.of(new Run(entry.subtitle(), fonts.italic)), MARGIN_X, BODY_SIZE);
        }
        for (String bullet : entry.bullets()) {
            writer.bullet(bullet, BODY_SIZE);
        }
        writer.space(2f);
    }

    /** "Languages: Java, Python": the category before the first ": " is bold, as in the Typst template. */
    static List<Run> skillRow(Fonts fonts, String row) {
        int colon = row.indexOf(": ");
        if (colon <= 0) {
            return List.of(new Run(row, fonts.regular));
        }
        return List.of(new Run(row.substring(0, colon + 1), fonts.bold), new Run(row.substring(colon + 1), fonts.regular));
    }

    /** A piece of text in one font. */
    record Run(String text, PDFont font) {}

    /** Helvetica in three styles; all share WinAnsi, so one sanitizer serves them all. */
    static final class Fonts {
        final PDFont regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        final PDFont bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
        final PDFont italic = new PDType1Font(Standard14Fonts.FontName.HELVETICA_OBLIQUE);
        final WinAnsiText text = new WinAnsiText(regular);
    }

    /**
     * Writes top to bottom, starting a new page when the next line would cross the bottom margin.
     * The page-fit loop counts those pages; it never relies on clipping.
     */
    static final class Writer implements AutoCloseable {

        private final PDDocument pdf;
        private final Fonts fonts;
        private final float width = PAGE.getWidth() - 2 * MARGIN_X;
        private PDPage page;
        private PDPageContentStream content;
        private float y;

        Writer(PDDocument pdf, Fonts fonts) {
            this.pdf = pdf;
            this.fonts = fonts;
            newPage();
        }

        void heading(String title) {
            space(7f);
            ensureRoom(HEADING_SIZE * LEADING + 4f);
            line(List.of(new Run(title, fonts.bold)), MARGIN_X, HEADING_SIZE);
            y -= 2.5f;
            stroke(MARGIN_X, y, MARGIN_X + width, y);
            y -= 4f;
        }

        void centered(List<Run> runs, float size) {
            for (List<Run> line : wrap(runs, width, size)) {
                ensureRoom(size * LEADING);
                float lineWidth = width(line, size);
                line(line, MARGIN_X + (width - lineWidth) / 2, size);
            }
        }

        /** The contact items, centered, joined by separators, each with a URL clickable. */
        void contacts(List<Contact> contacts, float size) {
            List<List<Contact>> lines = new ArrayList<>();
            List<Contact> current = new ArrayList<>();
            float currentWidth = 0;
            float separator = textWidth(CONTACT_SEPARATOR, fonts.regular, size);
            for (Contact contact : contacts) {
                float itemWidth = textWidth(contact.text(), fonts.regular, size);
                float needed = current.isEmpty() ? itemWidth : currentWidth + separator + itemWidth;
                if (!current.isEmpty() && needed > width) {
                    lines.add(current);
                    current = new ArrayList<>();
                    needed = itemWidth;
                }
                current.add(contact);
                currentWidth = needed;
            }
            if (!current.isEmpty()) {
                lines.add(current);
            }
            for (List<Contact> line : lines) {
                ensureRoom(size * LEADING);
                List<Run> runs = new ArrayList<>();
                for (int i = 0; i < line.size(); i++) {
                    if (i > 0) {
                        runs.add(new Run(CONTACT_SEPARATOR, fonts.regular));
                    }
                    runs.add(new Run(line.get(i).text(), fonts.regular));
                }
                float x = MARGIN_X + (width - width(runs, size)) / 2;
                float baseline = line(runs, x, size);
                for (int i = 0; i < line.size(); i++) {
                    Contact contact = line.get(i);
                    float itemWidth = textWidth(contact.text(), fonts.regular, size);
                    if (contact.url() != null) {
                        link(x, baseline, itemWidth, size, contact.url());
                    }
                    x += itemWidth + separator;
                }
            }
        }

        /** Bold title on the left, dates flush right on the same line; a long title wraps before the dates. */
        void titleWithDates(String title, String dates, float size) {
            String safeDates = dates == null ? "" : dates;
            float datesWidth = safeDates.isBlank() ? 0 : textWidth(safeDates, fonts.regular, size) + 8f;
            List<List<Run>> lines = wrap(List.of(new Run(title == null ? "" : title, fonts.bold)), width - datesWidth, size);
            space(1.5f);
            for (int i = 0; i < lines.size(); i++) {
                ensureRoom(size * LEADING);
                float baseline = line(lines.get(i), MARGIN_X, size);
                if (i == 0 && !safeDates.isBlank()) {
                    show(safeDates, fonts.regular, size, MARGIN_X + width - (datesWidth - 8f), baseline);
                }
            }
        }

        void bullet(String text, float size) {
            List<List<Run>> lines = wrap(List.of(new Run(text, fonts.regular)), width - BULLET_TEXT_INDENT, size);
            for (int i = 0; i < lines.size(); i++) {
                ensureRoom(size * LEADING);
                float baseline = line(lines.get(i), MARGIN_X + BULLET_TEXT_INDENT, size);
                if (i == 0) {
                    show(BULLET, fonts.regular, size, MARGIN_X + BULLET_INDENT, baseline);
                }
            }
        }

        void paragraph(List<Run> runs, float x, float size) {
            for (List<Run> line : wrap(runs, width - (x - MARGIN_X), size)) {
                ensureRoom(size * LEADING);
                line(line, x, size);
            }
        }

        void space(float points) {
            y -= points;
        }

        /** Writes one line at the current position and moves down; returns its baseline. */
        private float line(List<Run> runs, float x, float size) {
            float baseline = y - size;
            float cursor = x;
            for (Run run : runs) {
                show(run.text(), run.font(), size, cursor, baseline);
                cursor += textWidth(run.text(), run.font(), size);
            }
            y -= size * LEADING;
            return baseline;
        }

        /**
         * Greedy word wrap across runs of different fonts. A word longer than the line (a long URL) is
         * put on a line of its own rather than split, so it stays searchable.
         */
        List<List<Run>> wrap(List<Run> runs, float maxWidth, float size) {
            List<List<Run>> lines = new ArrayList<>();
            List<Run> current = new ArrayList<>();
            float currentWidth = 0;
            for (Run run : runs) {
                String clean = fonts.text.sanitize(run.text()).replaceAll(" +", " ");
                for (String word : clean.split("(?<= )")) {
                    if (word.isEmpty()) {
                        continue;
                    }
                    float wordWidth = textWidth(word.stripTrailing(), run.font(), size);
                    if (!current.isEmpty() && currentWidth + wordWidth > maxWidth) {
                        lines.add(trimEnd(current));
                        current = new ArrayList<>();
                        currentWidth = 0;
                        word = word.stripLeading();
                        if (word.isEmpty()) {
                            continue;
                        }
                    }
                    current.add(new Run(word, run.font()));
                    currentWidth += textWidth(word, run.font(), size);
                }
            }
            if (!current.isEmpty()) {
                lines.add(trimEnd(current));
            }
            return lines;
        }

        private static List<Run> trimEnd(List<Run> line) {
            List<Run> trimmed = new ArrayList<>(line);
            Run last = trimmed.getLast();
            trimmed.set(trimmed.size() - 1, new Run(last.text().stripTrailing(), last.font()));
            return trimmed;
        }

        private float width(List<Run> runs, float size) {
            float total = 0;
            for (Run run : runs) {
                total += textWidth(run.text(), run.font(), size);
            }
            return total;
        }

        private float textWidth(String text, PDFont font, float size) {
            try {
                return font.getStringWidth(fonts.text.sanitize(text)) / 1000f * size;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private void show(String text, PDFont font, float size, float x, float baseline) {
            String clean = fonts.text.sanitize(text);
            if (clean.isEmpty()) {
                return;
            }
            try {
                content.beginText();
                content.setFont(font, size);
                content.newLineAtOffset(x, baseline);
                content.showText(clean);
                content.endText();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private void stroke(float x1, float y1, float x2, float y2) {
            try {
                content.setLineWidth(0.6f);
                content.moveTo(x1, y1);
                content.lineTo(x2, y2);
                content.stroke();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private void link(float x, float baseline, float width, float size, String url) {
            PDAnnotationLink link = new PDAnnotationLink();
            PDBorderStyleDictionary border = new PDBorderStyleDictionary();
            border.setWidth(0);
            link.setBorderStyle(border);
            link.setRectangle(new PDRectangle(x, baseline - 2f, width, size + 3f));
            PDActionURI action = new PDActionURI();
            action.setURI(url);
            link.setAction(action);
            try {
                page.getAnnotations().add(link);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private void ensureRoom(float height) {
            if (y - height < MARGIN_BOTTOM) {
                newPage();
            }
        }

        private void newPage() {
            try {
                if (content != null) {
                    content.close();
                }
                page = new PDPage(PAGE);
                pdf.addPage(page);
                content = new PDPageContentStream(pdf, page);
                y = PAGE.getHeight() - MARGIN_TOP;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        @Override
        public void close() throws IOException {
            content.close();
        }
    }
}
