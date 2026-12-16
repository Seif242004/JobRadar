package com.jobradar.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PasswordPolicyTest {

    @Test
    void acceptsTenCharacters() {
        assertThat(PasswordPolicy.violations("correcthor", "seif@example.com")).isEmpty();
    }

    @Test
    void rejectsNineCharacters() {
        assertThat(PasswordPolicy.violations("correctho", "seif@example.com"))
                .containsExactly("must be at least 10 characters");
    }

    @Test
    void countsCodePointsNotUtf16Units() {
        // Ten emoji are ten characters even though each takes two UTF-16 units.
        String tenEmoji = "😀".repeat(10);
        assertThat(PasswordPolicy.violations(tenEmoji, null)).doesNotContain("must be at least 10 characters");
        assertThat(PasswordPolicy.violations("😀".repeat(5), null)).contains("must be at least 10 characters");
    }

    @Test
    void rejectsMoreThanSeventyTwoBytesBecauseBcryptWouldTruncate() {
        assertThat(PasswordPolicy.violations("a1".repeat(36), null)).isEmpty();
        assertThat(PasswordPolicy.violations("a1".repeat(36) + "x", null)).containsExactly("must be at most 72 bytes");
        // 25 three-byte characters = 75 bytes.
        assertThat(PasswordPolicy.violations("€".repeat(25), null)).contains("must be at most 72 bytes");
    }

    @Test
    void rejectsASingleRepeatedCharacter() {
        assertThat(PasswordPolicy.violations("aaaaaaaaaaaa", null)).containsExactly("must not repeat a single character");
    }

    @Test
    void rejectsWhitespaceOnly() {
        assertThat(PasswordPolicy.violations("            ", null)).contains("must not be only whitespace");
    }

    @Test
    void rejectsTheEmailAddressItselfIgnoringCase() {
        assertThat(PasswordPolicy.violations("Seif@Example.com", "seif@example.com"))
                .containsExactly("must not be your email address");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " "})
    void requiresAPassword(String blank) {
        assertThat(PasswordPolicy.violations(blank, null)).isNotEmpty();
        assertThat(PasswordPolicy.violations(null, null)).containsExactly("password is required");
    }

    @Test
    void checkThrowsWithEveryViolation() {
        assertThatThrownBy(() -> PasswordPolicy.check("aaa", null))
                .isInstanceOf(WeakPasswordException.class)
                .satisfies(e -> assertThat(((WeakPasswordException) e).violations())
                        .containsExactly("must be at least 10 characters", "must not repeat a single character"));
    }
}
