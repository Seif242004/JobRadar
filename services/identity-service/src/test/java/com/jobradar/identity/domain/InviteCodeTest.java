package com.jobradar.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class InviteCodeTest {

    @Test
    void codesAreFourGroupsOfFourUnambiguousSymbols() {
        String code = InviteCode.generate(new SecureRandom());
        assertThat(code).matches("[A-HJKMNP-Z2-9]{4}(-[A-HJKMNP-Z2-9]{4}){3}");
        assertThat(code).doesNotContain("0", "O", "1", "I", "L");
    }

    @Test
    void codesDoNotRepeat() {
        SecureRandom random = new SecureRandom();
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            codes.add(InviteCode.generate(random));
        }
        assertThat(codes).hasSize(10_000);
    }

    @Test
    void normalizationForgivesCaseSpacesAndMissingDashes() {
        assertThat(InviteCode.normalize("abcd efgh jkmn pqrs")).isEqualTo("ABCD-EFGH-JKMN-PQRS");
        assertThat(InviteCode.normalize("abcdefghjkmnpqrs")).isEqualTo("ABCD-EFGH-JKMN-PQRS");
        assertThat(InviteCode.normalize(" ABCD-EFGH-JKMN-PQRS ")).isEqualTo("ABCD-EFGH-JKMN-PQRS");
        assertThat(InviteCode.normalize("short")).isEqualTo("SHORT");
    }
}
