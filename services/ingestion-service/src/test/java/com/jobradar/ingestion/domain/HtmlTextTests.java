package com.jobradar.ingestion.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class HtmlTextTests {

    @Test
    void plainDropsTagsDecodesEntitiesAndKeepsBlockBreaks() {
        assertThat(HtmlText.plain("<p>Java &amp; Spring&nbsp;Boot</p><ul><li>3+ years</li><li>SQL</li></ul>"))
                .isEqualTo("Java & Spring Boot\n3+ years\nSQL");
    }

    @Test
    void plainOfNothingIsNull() {
        assertThat(HtmlText.plain(null)).isNull();
        assertThat(HtmlText.plain("<p> </p>")).isNull();
    }

    @Test
    void unescapeDecodesNumericEntitiesAndAmpersandLast() {
        assertThat(HtmlText.unescape("&lt;p&gt;caf&#233; &#x2014; R&amp;D&lt;/p&gt;")).isEqualTo("<p>café — R&D</p>");
        assertThat(HtmlText.unescape("&amp;lt;")).isEqualTo("&lt;");
    }

    @Test
    void instantReadsTheFormsTheSourcesUse() {
        assertThat(HtmlText.instant("2026-10-23T18:47:07-04:00")).isEqualTo(Instant.parse("2026-10-23T22:47:07Z"));
        assertThat(HtmlText.instant("2026-11-10T11:01:20.785Z")).isEqualTo(Instant.parse("2026-11-10T11:01:20.785Z"));
        assertThat(HtmlText.instant("2026-10-27T12:56:13")).isEqualTo(Instant.parse("2026-10-27T12:56:13Z"));
        assertThat(HtmlText.instant("2026-12-01")).isEqualTo(Instant.parse("2026-12-01T00:00:00Z"));
    }

    @Test
    void anUnreadableTimestampIsTreatedAsAbsent() {
        assertThat(HtmlText.instant("yesterday")).isNull();
        assertThat(HtmlText.instant(null)).isNull();
    }
}
