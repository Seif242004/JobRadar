package com.jobradar.ingestion.infra.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.RemotePolicy;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Ported from v1's PageTextTests, extended to the fields v2 reads from a page. */
class HtmlPostingExtractorTests {

    @Test
    void jobPostingJsonLdIsPreferred() {
        String html = """
                <html><head><script type="application/ld+json">
                {"@context":"https://schema.org","@type":"JobPosting","title":"Backend Intern",
                 "description":"<p>Build <b>Java</b> services with Spring Boot.</p><ul><li>PostgreSQL</li><li>Docker</li></ul>",
                 "hiringOrganization":{"@type":"Organization","name":"Instabug"},
                 "jobLocation":{"@type":"Place","address":{"addressLocality":"Cairo","addressCountry":"EG"}},
                 "datePosted":"2026-11-01","validThrough":"2026-12-01T00:00:00+02:00","employmentType":["INTERN"]}
                </script></head><body><nav>Menu</nav><p>Cookie banner</p></body></html>""";

        HtmlPostingExtractor.Extracted job = HtmlPostingExtractor.extract(html).orElseThrow();

        assertThat(job.title()).isEqualTo("Backend Intern");
        assertThat(job.description()).contains("Build Java services with Spring Boot.", "PostgreSQL", "Docker")
                .doesNotContain("Cookie", "<p>");
        assertThat(job.companyName()).isEqualTo("Instabug");
        assertThat(job.location()).isEqualTo("Cairo, Egypt");
        assertThat(job.postedAt()).isEqualTo(Instant.parse("2026-11-01T00:00:00Z"));
        assertThat(job.deadline()).isEqualTo(Instant.parse("2026-11-30T22:00:00Z"));
        assertThat(job.employmentType()).isEqualTo("INTERN");
    }

    @Test
    void aGraphWrapperIsSearched() {
        String html = """
                <script type="application/ld+json">{"@graph":[{"@type":"Organization","name":"x"},
                {"@type":"JobPosting","title":"Data Analyst","description":"Python and SQL role",
                 "jobLocationType":"TELECOMMUTE"}]}</script>""";

        HtmlPostingExtractor.Extracted job = HtmlPostingExtractor.extract(html).orElseThrow();

        assertThat(job.description()).isEqualTo("Python and SQL role");
        assertThat(job.remotePolicy()).isEqualTo(RemotePolicy.REMOTE);
    }

    @Test
    void malformedJsonLdFallsBackToThePage() {
        String html = "<script type=\"application/ld+json\">{not json</script><h1>QA Engineer</h1><p>Test things.</p>";

        assertThat(HtmlPostingExtractor.extract(html)).get()
                .extracting(HtmlPostingExtractor.Extracted::title).isEqualTo("QA Engineer");
    }

    @Test
    void withoutStructuredDataTheMainTextIsUsedAndNoiseDropped() {
        String html = "<html><head><title>Careers</title><meta property=\"og:site_name\" content=\"Acme\">"
                + "<style>.a{}</style></head><body><header>Site</header>"
                + "<main><h1>Graduate Engineer</h1><p>Work with Kubernetes and Go.</p></main>"
                + "<footer>Legal</footer><script>var x=1;</script></body></html>";

        HtmlPostingExtractor.Extracted job = HtmlPostingExtractor.extract(html).orElseThrow();

        assertThat(job.title()).isEqualTo("Graduate Engineer");
        assertThat(job.companyName()).isEqualTo("Acme");
        assertThat(job.description()).contains("Graduate Engineer", "Kubernetes and Go.").doesNotContain("Site", "Legal", "var x");
    }

    @Test
    void nothingToReadIsEmpty() {
        assertThat(HtmlPostingExtractor.extract("")).isEmpty();
        assertThat(HtmlPostingExtractor.extract("<html><body><p>just text</p></body></html>")).isEmpty();
    }
}
