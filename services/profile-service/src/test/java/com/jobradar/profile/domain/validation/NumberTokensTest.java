package com.jobradar.profile.domain.validation;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class NumberTokensTest {

    @Test
    void findsPercentagesCountsAndMultipliers() {
        assertThat(NumberTokens.find("Cut latency by 40% for 15+ services, 2x faster, 10k users, $1.2M saved"))
                .extracting(NumberTokens.NumberToken::identity)
                .containsExactly("40%", "15", "2x", "10000", "1200000");
    }

    @Test
    void sameValueWrittenDifferentlyIsTheSameClaim() {
        assertThat(NumberTokens.identities("1,000 requests")).containsExactly("1000");
        assertThat(NumberTokens.identities("1000 requests")).containsExactly("1000");
        assertThat(NumberTokens.identities("10K events")).containsExactly("10000");
        assertThat(NumberTokens.identities("40 percent")).containsExactly("40%");
        assertThat(NumberTokens.identities("40 %")).containsExactly("40%");
    }

    @Test
    void aCountIsNotAPercentage() {
        assertThat(NumberTokens.identities("40 users")).doesNotContain("40%");
    }

    @Test
    void digitsInsideNamesAreNotNumbers() {
        assertThat(NumberTokens.find("Deployed to AWS S3 and EC2 with HTTP2 on Web3")).isEmpty();
        assertThat(NumberTokens.find("the 3rd release")).isEmpty();
    }

    @Test
    void metricsKeepTheUsersSpelling() {
        assertThat(NumberTokens.metrics("Improved throughput 40% across 15+ services (40% again)"))
                .containsExactly("40%", "15+");
    }
}
