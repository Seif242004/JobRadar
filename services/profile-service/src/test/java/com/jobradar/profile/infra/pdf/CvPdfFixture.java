package com.jobradar.profile.infra.pdf;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

/** Builds CV PDFs in memory, so tests need no binary fixtures in the repository. */
public final class CvPdfFixture {

    private CvPdfFixture() {}

    /** One line of text per entry; a line starting with "#" is set in bold as a heading. */
    public static byte[] pdf(List<String> lines) {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            float y = page.getMediaBox().getHeight() - 50;
            PDPageContentStream content = new PDPageContentStream(document, page);
            for (String line : lines) {
                if (y < 50) {
                    content.close();
                    page = new PDPage(PDRectangle.A4);
                    document.addPage(page);
                    y = page.getMediaBox().getHeight() - 50;
                    content = new PDPageContentStream(document, page);
                }
                boolean heading = line.startsWith("#");
                String text = heading ? line.substring(1) : line;
                if (!text.isEmpty()) {
                    content.beginText();
                    content.setFont(heading ? bold : regular, heading ? 12 : 10);
                    content.newLineAtOffset(50, y);
                    content.showText(text);
                    content.endText();
                }
                y -= heading ? 18 : 14;
            }
            content.close();
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A realistic one-page CV. */
    public static byte[] sampleCv() {
        return pdf(List.of(
                "#Omar Hassan",
                "Cairo, Egypt | +20 111 222 3333 | omar.hassan@example.com",
                "github.com/omarh | linkedin.com/in/omar-hassan",
                "",
                "#WORK EXPERIENCE",
                "Nile Payments — Backend Engineering Intern                         Jul 2025 – Sep 2025",
                "• Built 12 REST endpoints in Spring Boot for the merchant onboarding flow, backed by",
                "PostgreSQL and covered by Testcontainers integration tests.",
                "• Reduced report generation time by 35% by moving it to a Kafka consumer.",
                "",
                "#Projects",
                "Campus Marketplace",
                "- React and Node.js marketplace used by 300 students.",
                "",
                "#Skills",
                "Languages: Java, Python, TypeScript",
                "Tools: Docker, Git, Linux",
                "",
                "#Education",
                "Example University",
                "B.Sc. Computer Engineering   2022 – 2027"));
    }
}
