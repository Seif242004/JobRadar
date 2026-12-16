package com.jobradar.matching.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RerankVerdictTest {

    @Test
    void anIntegerFitAndAShortReasonAreValid() {
        assertThat(RerankVerdict.validate(82, " Strong Spring Boot match. ")).contains(new RerankVerdict(82, "Strong Spring Boot match."));
        assertThat(RerankVerdict.validate(82.0, "ok")).contains(new RerankVerdict(82, "ok"));
        assertThat(RerankVerdict.validate(0, "no")).isPresent();
        assertThat(RerankVerdict.validate(100, "yes")).isPresent();
    }

    @Test
    void fitsOutsideTheRangeOrFractionalAreInvalid() {
        assertThat(RerankVerdict.validate(101, "x")).isEmpty();
        assertThat(RerankVerdict.validate(-1, "x")).isEmpty();
        assertThat(RerankVerdict.validate(82.5, "x")).isEmpty();
        assertThat(RerankVerdict.validate(null, "x")).isEmpty();
    }

    @Test
    void reasonsMustBeOneNonBlankLineOfAtMost140Characters() {
        assertThat(RerankVerdict.validate(50, "a".repeat(140))).isPresent();
        assertThat(RerankVerdict.validate(50, "a".repeat(141))).isEmpty();
        assertThat(RerankVerdict.validate(50, "  ")).isEmpty();
        assertThat(RerankVerdict.validate(50, "one\ntwo")).isEmpty();
        assertThat(RerankVerdict.validate(50, null)).isEmpty();
    }
}
