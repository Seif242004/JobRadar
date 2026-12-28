package com.jobradar.matching.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Wordings taken from postings that were open in Egypt on 2026-12-27. */
class YearsAskedTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            1–3 years of experience in accounting       | 1
            1-3 years of experience                     | 1
            0 to 1 year max in accounting experience    | 0
            1 year to 3 years of relevant experience    | 1
            experience: 1 — 2 yrs                       | 1
            minimum of two (2) years of experience      | 2
            at least five years' experience             | 5
            3 or more years of experience               | 3
            • +2 years of experience in sales           | 2
            1–5+ years of professional experience       | 1
            خبرة من ٢ إلى ٣ سنوات في المبيعات           | 2
            خبرة لا تقل عن 4 سنوات                      | 4
            """)
    void readsTheLowerEndOfARange(String text, int years) {
        assertThat(YearsAsked.all(text)).containsExactly(years);
    }

    @ParameterizedTest
    @ValueSource(strings = {"over 55-year heritage", "a 1-year fixed-term contract", "We have 10 years in business", "",
            "founded 25 years ago"})
    void otherYearsAreNotExperience(String text) {
        assertThat(YearsAsked.all(text)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            1–3 years of experience in accounting                                          | true
            0-2 years of experience                                                        | true
            4+ years of professional experience. 1+ years building LLM products            | false
            2+ years of experience                                                         | false
            Knows Excel well                                                               | false
            """)
    void aBeginnerCanApplyWhereAYearAtMostIsAsked(String text, boolean expected) {
        assertThat(YearsAsked.aYearAtMost(text)).isEqualTo(expected);
    }
}
