package com.jobradar.ingestion.infra.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.ingestion.application.port.CompanySite;
import org.junit.jupiter.api.Test;

class CompanySiteExtractorTests {

    @Test
    void theSiteNameAndDescriptionTagsWin() {
        CompanySite site = CompanySiteExtractor.extract("https://acme.com", """
                <html><head><title>Home | Acme Health</title>
                <meta property="og:site_name" content="Acme">
                <meta name="description" content="Acme builds  clinic software
                 for pharmacies in Egypt.">
                </head><body><a href="mailto:careers@acme.com">Careers</a></body></html>""");

        assertThat(site.name()).isEqualTo("Acme");
        assertThat(site.description()).isEqualTo("Acme builds clinic software for pharmacies in Egypt.");
        assertThat(site.contactEmails()).containsExactly("careers@acme.com");
        assertThat(site.url()).isEqualTo("https://acme.com");
    }

    @Test
    void withoutTagsTheTitleAndFirstRealParagraphAreUsed() {
        CompanySite site = CompanySiteExtractor.extract("https://acme.com", """
                <html><head><title>Home - Acme</title></head><body>
                <p>Menu</p>
                <p>We help logistics teams in Cairo plan routes and track every delivery in real time.</p>
                </body></html>""");

        assertThat(site.name()).isEqualTo("Acme");
        assertThat(site.description()).startsWith("We help logistics teams in Cairo");
    }

    @Test
    void anEmptyPageGivesNothingAndLongTextIsCutAtAWord() {
        CompanySite site = CompanySiteExtractor.extract("https://acme.com", "<html><body></body></html>");
        assertThat(site.name()).isNull();
        assertThat(site.description()).isNull();
        assertThat(site.contactEmails()).isEmpty();

        String cut = CompanySiteExtractor.cut("word ".repeat(100).strip(), 30);
        assertThat(cut).hasSizeLessThanOrEqualTo(31).endsWith("word…");
    }
}
