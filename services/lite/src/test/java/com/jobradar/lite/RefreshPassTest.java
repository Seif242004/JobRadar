package com.jobradar.lite;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.lite.RefreshPass.Counts;
import com.jobradar.lite.RefreshPass.Progress;
import com.jobradar.lite.RefreshPass.Step;
import org.junit.jupiter.api.Test;

class RefreshPassTest {

    private static final Counts QUIET = new Counts(0, 0, 100);
    private static final Counts FAILED = new Counts(0, 5, 100);

    private final Progress progress = new Progress();

    @Test
    void finishesAfterThreeQuietReadsInARow() {
        assertThat(progress.after(QUIET, true)).isEqualTo(Step.WAIT);
        assertThat(progress.after(QUIET, true)).isEqualTo(Step.WAIT);
        assertThat(progress.after(QUIET, true)).isEqualTo(Step.FINISH);
    }

    @Test
    void aSourceStillGoingOrABusyBusStartsTheCountAgain() {
        progress.after(QUIET, true);
        progress.after(QUIET, true);
        assertThat(progress.after(new Counts(1, 0, 100), true)).isEqualTo(Step.WAIT);
        progress.after(QUIET, true);
        progress.after(QUIET, true);
        assertThat(progress.after(QUIET, false)).isEqualTo(Step.WAIT);
        progress.after(QUIET, true);
        progress.after(QUIET, true);
        assertThat(progress.after(QUIET, true)).isEqualTo(Step.FINISH);
    }

    @Test
    void failedEventsGoOutOnceMoreAndThenNoLongerHoldThePass() {
        progress.after(FAILED, true);
        progress.after(FAILED, true);
        assertThat(progress.after(FAILED, true)).isEqualTo(Step.RETRY);
        // Being sent again.
        assertThat(progress.after(FAILED, false)).isEqualTo(Step.WAIT);
        progress.after(FAILED, true);
        progress.after(FAILED, true);
        assertThat(progress.after(FAILED, true)).isEqualTo(Step.FINISH);
    }
}
