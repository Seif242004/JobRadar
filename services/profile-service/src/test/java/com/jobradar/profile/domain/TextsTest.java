package com.jobradar.profile.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class TextsTest {

    @Test
    void slugsAreLowerCaseAsciiWithSingleDashes() {
        assertThat(Texts.slug("Spring Boot")).isEqualTo("spring-boot");
        assertThat(Texts.slug("  C# / .NET  ")).isEqualTo("c#-net");
        assertThat(Texts.slug("Café Résumé")).isEqualTo("cafe-resume");
        assertThat(Texts.slug("---")).isEmpty();
    }

    @Test
    void aLongRunOfSeparatorsIsSluggedQuickly() {
        String hostile = "a" + " -".repeat(50_000) + "!";
        assertTimeoutPreemptively(Duration.ofSeconds(1), () -> assertThat(Texts.slug(hostile)).isEqualTo("a"));
    }
}
