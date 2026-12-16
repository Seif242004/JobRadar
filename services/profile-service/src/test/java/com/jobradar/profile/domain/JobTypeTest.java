package com.jobradar.profile.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class JobTypeTest {

    @Test
    void readsWorkingStudentInItsCommonSpellings() {
        assertThat(JobType.fromLabel("working student")).contains(JobType.WORKING_STUDENT);
        assertThat(JobType.fromLabel("Working-Student")).contains(JobType.WORKING_STUDENT);
        assertThat(JobType.fromLabel("Werkstudent")).contains(JobType.WORKING_STUDENT);
    }

    @Test
    void keepsTheOlderSpellings() {
        assertThat(JobType.fromLabel("intern")).contains(JobType.INTERNSHIP);
        assertThat(JobType.fromLabel("full-time")).contains(JobType.FULL_TIME);
        assertThat(JobType.fromLabel("gig")).isEmpty();
    }
}
