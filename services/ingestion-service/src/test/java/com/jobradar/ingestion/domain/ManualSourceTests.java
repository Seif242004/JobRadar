package com.jobradar.ingestion.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ManualSourceTests {

    @Test
    void theSameLinkPastedTwiceGetsTheSameId() {
        assertThat(ManualSource.urlId("https://acme.com/jobs/1?utm_source=x#top"))
                .isEqualTo(ManualSource.urlId("HTTPS://ACME.com/jobs/1/"))
                .startsWith("url:")
                .hasSize(4 + 32);
    }

    @Test
    void theSameTextPastedTwiceGetsTheSameIdWhateverTheSpacing() {
        assertThat(ManualSource.textId("Backend Engineer\n\nCairo")).isEqualTo(ManualSource.textId(" backend engineer  cairo "));
        assertThat(ManualSource.textId("Backend Engineer")).isNotEqualTo(ManualSource.textId("Frontend Engineer"));
    }
}
