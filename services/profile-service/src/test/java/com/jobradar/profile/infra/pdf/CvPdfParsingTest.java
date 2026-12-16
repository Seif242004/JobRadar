package com.jobradar.profile.infra.pdf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.jobradar.profile.application.port.PdfTextExtractor;
import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.Link;
import com.jobradar.profile.domain.cv.CvTextParser;
import com.jobradar.profile.domain.cv.ParsedCv;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** End to end through PDFBox: a generated PDF goes in, header fields and bullets come out. */
class CvPdfParsingTest {

    private final PdfBoxTextExtractor extractor = new PdfBoxTextExtractor();
    private final CvTextParser parser = new CvTextParser();

    @Test
    void parsesAGeneratedCvPdf() {
        ParsedCv parsed = parser.parse(extractor.extractText(CvPdfFixture.sampleCv()));

        assertThat(parsed.header().fullName()).isEqualTo("Omar Hassan");
        assertThat(parsed.header().email()).isEqualTo("omar.hassan@example.com");
        assertThat(parsed.header().phone()).isEqualTo("+20 111 222 3333");
        assertThat(parsed.header().location()).isEqualTo("Cairo, Egypt");
        assertThat(parsed.header().links()).containsExactly(
                new Link("GitHub", "https://github.com/omarh"),
                new Link("LinkedIn", "https://linkedin.com/in/omar-hassan"));

        assertThat(parsed.bullets())
                .extracting(ParsedCv.Bullet::section, ParsedCv.Bullet::group, ParsedCv.Bullet::text)
                .containsExactly(
                        tuple(BulletSection.EXPERIENCE, "Nile Payments — Backend Engineering Intern",
                                "Built 12 REST endpoints in Spring Boot for the merchant onboarding flow, backed by"
                                        + " PostgreSQL and covered by Testcontainers integration tests."),
                        tuple(BulletSection.EXPERIENCE, "Nile Payments — Backend Engineering Intern",
                                "Reduced report generation time by 35% by moving it to a Kafka consumer."),
                        tuple(BulletSection.PROJECT, "Campus Marketplace",
                                "React and Node.js marketplace used by 300 students."),
                        tuple(BulletSection.SKILL, null, "Languages: Java, Python, TypeScript"),
                        tuple(BulletSection.SKILL, null, "Tools: Docker, Git, Linux"),
                        tuple(BulletSection.EDUCATION, "Example University — B.Sc. Computer Engineering",
                                "Example University — B.Sc. Computer Engineering"));
    }

    @Test
    void bytesThatAreNotAPdfAreRejected() {
        assertThatThrownBy(() -> extractor.extractText("hello".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(PdfTextExtractor.UnreadablePdfException.class);
    }
}
