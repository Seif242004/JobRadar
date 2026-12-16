package com.jobradar.matching.infra.jdbc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobradar.matching.Fixtures;
import org.junit.jupiter.api.Test;

class PgVectorTest {

    @Test
    void aVectorIsWrittenInPgvectorsTextForm() {
        assertThat(PgVector.literal(new float[] {0.25f, -1f, 3.5e-4f})).isEqualTo("[0.25,-1.0,3.5E-4]");
    }

    @Test
    void theTextFormReadsBackToTheSameVector() {
        float[] vector = Fixtures.axis(7);
        vector[3] = -0.123456f;

        assertThat(PgVector.parse(PgVector.literal(vector))).containsExactly(vector);
    }

    @Test
    void postgresOwnSpacingIsAccepted() {
        assertThat(PgVector.parse(" [1, 2.5,-3] ")).containsExactly(1f, 2.5f, -3f);
    }

    @Test
    void nanInfinityAndEmptyVectorsAreRefusedBeforeTheyReachTheDatabase() {
        assertThatThrownBy(() -> PgVector.literal(new float[] {1f, Float.NaN})).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PgVector.literal(new float[] {Float.POSITIVE_INFINITY}))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PgVector.literal(new float[0])).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void somethingThatIsNotAVectorLiteralIsRefused() {
        assertThatThrownBy(() -> PgVector.parse("{1,2}")).isInstanceOf(IllegalArgumentException.class);
    }
}
