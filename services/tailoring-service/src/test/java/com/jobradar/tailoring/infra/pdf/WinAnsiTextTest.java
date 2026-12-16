package com.jobradar.tailoring.infra.pdf;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

class WinAnsiTextTest {

    private final WinAnsiText text = new WinAnsiText(new PDType1Font(Standard14Fonts.FontName.HELVETICA));

    @Test
    void latin1AndTypographicMarksAreKept() {
        assertThat(text.sanitize("Café – naïve “quotes” • €5 …"))
                .isEqualTo("Café – naïve “quotes” • €5 …");
    }

    @Test
    void commonSymbolsBecomeAsciiEquivalents() {
        assertThat(text.sanitize("a → b ≥ c − d ✓")).isEqualTo("a -> b >= c - d v");
    }

    @Test
    void accentedLettersOutsideWinAnsiLoseTheirAccent() {
        assertThat(text.sanitize("ő ć ş")).isEqualTo("o c s");
    }

    @Test
    void otherScriptsAndEmojiBecomeQuestionMarksAndWhitespaceBecomesSpaces() {
        assertThat(text.sanitize("עב 🚀")).isEqualTo("?? ?");
        assertThat(text.sanitize("a\tb\nc d​e")).isEqualTo("a b c de");
        assertThat(text.sanitize(null)).isEmpty();
    }
}
