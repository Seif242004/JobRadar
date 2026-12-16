package com.jobradar.ingestion.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.contracts.events.RemotePolicy;
import org.junit.jupiter.api.Test;

class PostingNormalizerTests {

    @Test
    void contentHashIgnoresCasePunctuationAndSpacing() {
        String a = PostingNormalizer.contentHash("Instabug", "Backend Engineer (Java)", "Cairo, Egypt");
        String b = PostingNormalizer.contentHash(" instabug ", "backend engineer - java", "Cairo  Egypt");

        assertThat(a).isEqualTo(b).hasSize(64);
    }

    @Test
    void contentHashIgnoresLegalSuffixes() {
        assertThat(PostingNormalizer.contentHash("Acme Inc.", "Backend Engineer", "Cairo"))
                .isEqualTo(PostingNormalizer.contentHash("ACME", "Backend Engineer", "Cairo"));
        assertThat(PostingNormalizer.companyKey("Canonical Ltd")).isEqualTo("canonical");
    }

    @Test
    void contentHashDiffersWhenTitleCompanyOrLocationDiffers() {
        String base = PostingNormalizer.contentHash("Instabug", "Backend Engineer", "Cairo");

        assertThat(PostingNormalizer.contentHash("Instabug", "Frontend Engineer", "Cairo")).isNotEqualTo(base);
        assertThat(PostingNormalizer.contentHash("Paymob", "Backend Engineer", "Cairo")).isNotEqualTo(base);
        assertThat(PostingNormalizer.contentHash("Instabug", "Backend Engineer", "Remote")).isNotEqualTo(base);
    }

    @Test
    void contentHashKeepsArabicLetters() {
        // If non-Latin letters were stripped, every Arabic title would hash the same.
        assertThat(PostingNormalizer.contentHash("شركة", "مهندس برمجيات", "القاهرة"))
                .isNotEqualTo(PostingNormalizer.contentHash("شركة", "محاسب", "القاهرة"));
    }

    @Test
    void applyUrlLosesTrackingParametersFragmentAndTrailingSlash() {
        assertThat(PostingNormalizer.applyUrl(" HTTPS://Apply.Workable.com/acme/j/ABC123/?utm_source=linkedin&ref=x#apply "))
                .isEqualTo("https://apply.workable.com/acme/j/ABC123?ref=x");
    }

    @Test
    void emailTargetsAreLowerCasedAndBlankBecomesNull() {
        assertThat(PostingNormalizer.applyUrl("HR@Example.com")).isEqualTo("hr@example.com");
        assertThat(PostingNormalizer.applyUrl("  ")).isNull();
        assertThat(PostingNormalizer.applyUrl(null)).isNull();
    }

    @Test
    void levelIsReadFromTheTitle() {
        assertThat(PostingNormalizer.level("Backend Engineering Intern")).isEqualTo(Level.INTERN);
        assertThat(PostingNormalizer.level("Junior Java Developer")).isEqualTo(Level.JUNIOR);
        assertThat(PostingNormalizer.level("Senior Data Engineer")).isEqualTo(Level.SENIOR);
        assertThat(PostingNormalizer.level("Engineering Manager")).isIn(Level.LEAD, Level.UNKNOWN);
        assertThat(PostingNormalizer.level("Associate Director, Sales")).isNotEqualTo(Level.JUNIOR);
        assertThat(PostingNormalizer.level("Software Engineer")).isEqualTo(Level.UNKNOWN);
    }

    @Test
    void remotePolicyTrustsTheSourceFirstThenTheText() {
        assertThat(PostingNormalizer.remotePolicy(RemotePolicy.ONSITE, "Remote Engineer", null)).isEqualTo(RemotePolicy.ONSITE);
        assertThat(PostingNormalizer.remotePolicy(null, "Engineer", "Remote, Egypt")).isEqualTo(RemotePolicy.REMOTE);
        assertThat(PostingNormalizer.remotePolicy(null, "Engineer (Hybrid)", "Cairo")).isEqualTo(RemotePolicy.HYBRID);
        assertThat(PostingNormalizer.remotePolicy(null, "مهندس", "عن بعد")).isEqualTo(RemotePolicy.REMOTE);
        assertThat(PostingNormalizer.remotePolicy(null, "Engineer", "Cairo")).isEqualTo(RemotePolicy.UNKNOWN);
    }

    @Test
    void jobTypeComesFromTheHintThenTheTitle() {
        assertThat(PostingNormalizer.jobType("Full-time", "Engineer")).isEqualTo(JobType.FULL_TIME);
        assertThat(PostingNormalizer.jobType(null, "Summer Intern")).isEqualTo(JobType.INTERNSHIP);
        assertThat(PostingNormalizer.jobType("PART_TIME", null)).isEqualTo(JobType.PART_TIME);
        assertThat(PostingNormalizer.jobType("Contractor", null)).isEqualTo(JobType.CONTRACT);
        assertThat(PostingNormalizer.jobType(null, "Engineer")).isEqualTo(JobType.UNKNOWN);
    }
}
