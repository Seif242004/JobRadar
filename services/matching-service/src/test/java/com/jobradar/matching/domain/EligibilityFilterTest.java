package com.jobradar.matching.domain;

import static com.jobradar.matching.Fixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.matching.Fixtures;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.ParameterizedTest;

/** Hard filters: v1's tests ported unchanged in intent, then the rules v2 adds. */
class EligibilityFilterTest {

    private static final MatchingPreferences STUDENT = Fixtures.student();

    private static PostingSnapshot view(String title, String location, String remotePolicy, String description,
            Instant deadline, Instant postedAt, Instant firstSeenAt) {
        return new PostingSnapshot(UUID.randomUUID(), title, "Acme", location, remotePolicy, null, null, description,
                description == null ? 0 : description.length(), "greenhouse", 0.9, deadline, postedAt, firstSeenAt, null);
    }

    private static PostingSnapshot from(String company) {
        return new PostingSnapshot(UUID.randomUUID(), "Backend Engineer", company, "Cairo", null, null, null,
                "Fresh graduates welcome.", 24, "greenhouse", 0.9, null, null, NOW, null);
    }

    private static PostingSnapshot posting(String title, String location, String remotePolicy, Instant deadline) {
        // The description carries the early-career signal most tests are not about.
        return view(title, location, remotePolicy, "Open to fresh graduates.", deadline, null, NOW);
    }

    private static Eligibility check(String title, String location, String remotePolicy) {
        return EligibilityFilter.check(posting(title, location, remotePolicy, null), STUDENT, NOW);
    }

    private static MatchingPreferences prefs(List<String> levels, List<String> remote, List<String> jobTypes,
            List<String> titleKeywords, List<String> excludeKeywords, int maxYears) {
        return new MatchingPreferences(List.of(), levels, List.of("Cairo"), remote, jobTypes, 7, excludeKeywords,
                titleKeywords, maxYears, null);
    }

    private static PostingSnapshot withDescription(String title, String description) {
        String text = (description == null ? "" : description + " ") + "Fresh graduates welcome.";
        return view(title, "Cairo", null, text, null, null, NOW);
    }

    @Nested
    class PortedFromV1 {

        @Test
        void postingsInEgyptAreEligibleInEnglishAndArabic() {
            assertThat(check("Backend Engineer", "Cairo, Egypt", "onsite").eligible()).isTrue();
            assertThat(check("Backend Engineer", "Smart Village, Giza", null).eligible()).isTrue();
            assertThat(check("مهندس برمجيات", "القاهرة", null).eligible()).isTrue();
        }

        @Test
        void postingWithoutLocationIsPlacedByItsText() {
            var pasted = view("Backend Intern", null, null, "3-month internship in Cairo, Egypt. Open to students.", null, null, NOW);
            var unknown = view("Backend Intern", null, null, "Join our team. Open to students.", null, null, NOW);

            assertThat(EligibilityFilter.check(pasted, STUDENT, NOW).eligible()).isTrue();
            assertThat(EligibilityFilter.check(unknown, STUDENT, NOW).eligible()).isFalse();
        }

        @Test
        void postingsAbroadThatAreNotRemoteAreRejected() {
            Eligibility result = check("Backend Engineer", "Berlin, Germany", "onsite");

            assertThat(result.eligible()).isFalse();
            assertThat(result.reason()).isEqualTo("Outside Egypt and not remote");
        }

        @Test
        void remoteRolesAreEligibleWhenTheyNameNoPlaceOrARegionThatIncludesEgypt() {
            assertThat(check("Backend Engineer", "Remote", "remote").eligible()).isTrue();
            assertThat(check("Backend Engineer", "Worldwide", "remote").eligible()).isTrue();
            assertThat(check("Backend Engineer", "Remote - EMEA", "remote").eligible()).isTrue();
            assertThat(check("Backend Engineer", null, "REMOTE").eligible()).isTrue();
        }

        @Test
        void remoteRolesRestrictedToAnotherCountryAreRejected() {
            Eligibility result = check("Backend Engineer", "Remote - USA only", "remote");

            assertThat(result.eligible()).isFalse();
            assertThat(result.reason()).startsWith("Remote, but restricted to");
        }

        @Test
        void remoteRolesAreRejectedWhenTheProfileExcludesRemote() {
            var onsiteOnly = prefs(List.of(), List.of("HYBRID", "ONSITE"), List.of("FULL_TIME"), List.of(), List.of(), 2);

            Eligibility result = EligibilityFilter.check(posting("Backend Engineer", "Remote", "remote", null), onsiteOnly, NOW);

            assertThat(result.eligible()).isFalse();
            assertThat(result.reason()).isEqualTo("Remote role, and the profile excludes remote");
        }

        @Test
        void seniorRolesAreRejectedForAnEntryLevelProfileOnly() {
            assertThat(check("Senior Backend Engineer", "Cairo", null).eligible()).isFalse();
            assertThat(check("Sr. Software Engineer", "Cairo", null).eligible()).isFalse();
            assertThat(check("Engineering Manager", "Cairo", null).eligible()).isFalse();
            // "Leading" or "Leadership" must not trip the word-bounded "lead" rule.
            assertThat(check("Software Engineer, Leadership Tools", "Cairo", null).eligible()).isTrue();

            var experienced = prefs(List.of("MID", "SENIOR"), List.of(), List.of("FULL_TIME"), List.of(), List.of(), 2);
            assertThat(EligibilityFilter.check(posting("Senior Backend Engineer", "Cairo", null, null), experienced, NOW)
                    .eligible()).isTrue();
        }

        @Test
        void jobTypeMustBeOneTheProfileWants() {
            assertThat(check("Backend Engineering Intern", "Cairo", null).reason()).isEqualTo("In Egypt, internship");
            assertThat(check("Software Engineer", "Cairo", null).reason()).isEqualTo("In Egypt, full-time");

            Eligibility workingStudent = check("Working Student - Backend", "Cairo", null);
            assertThat(workingStudent.eligible()).isFalse();
            assertThat(workingStudent.reason()).isEqualTo("Job type working-student is not in the profile");
        }

        @Test
        void aPassedDeadlineRejectsAndAFutureOneDoesNot() {
            assertThat(EligibilityFilter.check(posting("Summer Internship", "Cairo", null, NOW.minus(Duration.ofHours(1))),
                    STUDENT, NOW).reason()).isEqualTo("Deadline has passed");
            assertThat(EligibilityFilter.check(posting("Summer Internship", "Cairo", null, NOW.plus(Duration.ofDays(5))),
                    STUDENT, NOW).eligible()).isTrue();
        }

        @Test
        void midLevelTitlesAndExperienceHeavyDescriptionsAreRejectedForEntryLevel() {
            var user = prefs(List.of("INTERN", "JUNIOR"), List.of(), List.of("INTERNSHIP", "FULL_TIME"), List.of(), List.of(), 2);

            assertThat(EligibilityFilter.check(withDescription("Software Engineer II", null), user, NOW).eligible()).isFalse();
            assertThat(EligibilityFilter.check(withDescription("Backend Developer", "Requires 5+ years of experience in Java"),
                    user, NOW).reason()).isEqualTo("Asks for 5+ years of experience");
            // Two years is within the limit, and an internship is never rejected on years.
            assertThat(EligibilityFilter.check(withDescription("Backend Developer", "1-2 years of experience"), user, NOW)
                    .eligible()).isTrue();
            assertThat(EligibilityFilter.check(withDescription("Backend Intern", "3+ years of experience preferred"), user, NOW)
                    .eligible()).isTrue();
        }

        @Test
        void yearsAskedUsesTheSmallestFigureAndIgnoresCompanyCopy() {
            assertThat(YearsAsked.least("3+ years Java, 1 year of experience with Spring")).isEqualTo(1);
            assertThat(YearsAsked.least("We have 10 years in business")).isZero();
            assertThat(YearsAsked.least(null)).isZero();
        }

        @Test
        void titleKeywordsAreRequiredAndExcludedWordsRejectOnWholeWords() {
            var user = prefs(List.of("INTERN", "JUNIOR"), List.of(), List.of("INTERNSHIP", "FULL_TIME"),
                    List.of("backend", "ai", "game"), List.of("sales"), 2);

            assertThat(EligibilityFilter.check(withDescription("Backend Engineer", null), user, NOW).eligible()).isTrue();
            assertThat(EligibilityFilter.check(withDescription("AI Engineer Intern", null), user, NOW).eligible()).isTrue();
            // "ai" must not match inside "maintenance".
            assertThat(EligibilityFilter.check(withDescription("Maintenance Technician", null), user, NOW).reason())
                    .isEqualTo("Title matches none of your target roles");
            assertThat(EligibilityFilter.check(withDescription("Backend Sales Engineer", null), user, NOW).reason())
                    .isEqualTo("Title has excluded word \"sales\"");
        }

        @Test
        void aHiddenCompanyIsTurnedDownByItsWholeNameOnly() {
            var user = prefs(List.of(), List.of(), List.of("FULL_TIME"), List.of(), List.of("company: ACME  Labs"), 2);

            assertThat(EligibilityFilter.check(from("Acme Labs"), user, NOW).reason()).isEqualTo("You hid jobs from Acme Labs");
            assertThat(EligibilityFilter.check(from("Acme"), user, NOW).eligible()).isTrue();
            assertThat(EligibilityFilter.check(from(null), user, NOW).eligible()).isTrue();
        }

        @Test
        void entryLevelCanBeSwitchedOff() {
            var user = prefs(List.of(), List.of(), List.of("FULL_TIME"), List.of(), List.of(), 2);

            assertThat(EligibilityFilter.check(withDescription("Senior Engineer", "8+ years of experience"), user, NOW)
                    .eligible()).isTrue();
        }

        @Test
        void aPostingWithNoEarlyCareerSignalIsRejectedForAnEntryLevelProfile() {
            var plain = view("Software Engineer", "Cairo", null, "Build services. ".repeat(60), null, null, NOW);

            Eligibility result = EligibilityFilter.check(plain, STUDENT, NOW);

            assertThat(result.eligible()).isFalse();
            assertThat(result.reason()).isEqualTo("No internship, graduate or junior signal in the posting");
        }

        @Test
        void graduateProgramsAndWorkingStudentRolesAreRecognisedFromTheTitle() {
            assertThat(EligibilityFilter.check(view("VOIS Graduate Program 2027", "Cairo", null, "", null, null, NOW),
                    STUDENT, NOW).eligible()).isTrue();
            var students = prefs(List.of("INTERN"), List.of(), List.of("working-student"), List.of(), List.of(), 2);
            assertThat(EligibilityFilter.check(view("Working Student - Software Development", "Cairo", null, "", null,
                    null, NOW), students, NOW).reason()).isEqualTo("In Egypt, working-student");
            assertThat(EligibilityFilter.check(view("Siemens Software Engineering Internship", "Cairo", null, "", null,
                    null, NOW), STUDENT, NOW).eligible()).isTrue();
        }

        @Test
        void aDescriptionPhraseForFreshGraduatesIsASignal() {
            var view = view("Software Engineer", "Cairo", null, "Ideal for fresh graduates.", null, null, NOW);

            assertThat(EligibilityFilter.check(view, STUDENT, NOW).eligible()).isTrue();
        }

        @Test
        void salesAndOtherNonTechTitlesAreRejectedEvenWithADeveloperWord() {
            Eligibility result = check("Sales - Pharmacies Channel Developer Intern", "Cairo", null);

            assertThat(result.eligible()).isFalse();
            assertThat(result.reason()).isEqualTo("Not a software or tech role");
        }

        @ParameterizedTest
        @ValueSource(strings = {"Administrative Assistant", "Office Assistant Intern", "Data Entry Clerk",
                "Account Management Intern", "Key Account Executive", "Customer Success Associate", "Payroll Specialist",
                "Junior Bookkeeper", "Call Center Agent (Fresh Graduates)", "Executive Assistant to the CEO",
                "Civil Engineer - Fresh Graduate"})
        void officeAdminAndServiceTitlesAreNotTechRoles(String title) {
            Eligibility result = check(title, "Cairo", null);

            assertThat(result.eligible()).isFalse();
            assertThat(result.reason()).isEqualTo("Not a software or tech role");
        }

        @Test
        void aTechWordStillKeepsAMixedTitle() {
            assertThat(check("Insurance Software Engineer Intern", "Cairo", null).eligible()).isTrue();
        }

        @Test
        void postingsOlderThanTheAgeLimitAreRejectedUsingTheirOwnDateFirst() {
            Instant old = NOW.minus(Duration.ofDays(8));
            var seenOld = view("Backend Intern", "Cairo", null, "Open to fresh graduates.", null, null, old);
            var postedOld = view("Backend Intern", "Cairo", null, "Open to fresh graduates.", null, old, NOW);
            var postedRecently = view("Backend Intern", "Cairo", null, "Open to fresh graduates.", null,
                    NOW.minus(Duration.ofDays(2)), old);

            assertThat(EligibilityFilter.check(seenOld, STUDENT, NOW).reason()).isEqualTo("Older than 7 days");
            assertThat(EligibilityFilter.check(postedOld, STUDENT, NOW).eligible()).isFalse();
            assertThat(EligibilityFilter.check(postedRecently, STUDENT, NOW).eligible()).isTrue();
        }

        @Test
        void aShortSnippetWithoutALevelIsKeptAndMarkedBecauseItCannotShowTheLevel() {
            var snippet = view("AI Software Engineer", "Cairo", null, "Build AI services.", null, null, NOW);

            Eligibility result = EligibilityFilter.check(snippet, STUDENT, NOW);

            assertThat(result.eligible()).isTrue();
            assertThat(result.reason()).contains("level not stated");
        }

        @Test
        void aMobileInternshipWithMarketingInTheTitleIsStillTech() {
            assertThat(check("Internship - Marketing & Mobile Flutter Development", "Cairo", null).eligible()).isTrue();
        }
    }

    @Nested
    class AddedInV2 {

        private PostingSnapshot structured(String level, String jobType, Double trust, String description) {
            return new PostingSnapshot(UUID.randomUUID(), "Software Engineer", "Acme", "Cairo, Egypt", "HYBRID", level,
                    jobType, description, description.length(), "lever", trust, null, null, NOW, null);
        }

        @Test
        void aPostingBelowTheTrustThresholdIsRejectedBeforeAnythingElse() {
            Eligibility result = EligibilityFilter.check(structured(null, null, 0.39, "Fresh graduates."), STUDENT, NOW);

            assertThat(result.eligible()).isFalse();
            assertThat(result.reason()).isEqualTo("Low trust score (0.39)");
            assertThat(EligibilityFilter.check(structured(null, null, 0.40, "Fresh graduates."), STUDENT, NOW).eligible()).isTrue();
            assertThat(EligibilityFilter.check(structured(null, null, null, "Fresh graduates."), STUDENT, NOW).eligible()).isTrue();
        }

        @Test
        void ingestionsLowTrustVerdictWinsEvenOnTheThresholdAndItsFlagsAreTheReason() {
            var payToApply = new PostingSnapshot(UUID.randomUUID(), "Software Engineer", "Acme", "Cairo, Egypt",
                    "HYBRID", null, null, "Fresh graduates.", 16, "lever", 0.40, true, List.of("PAY_TO_APPLY"), null,
                    null, NOW, null);

            Eligibility result = EligibilityFilter.check(payToApply, STUDENT, NOW);

            assertThat(result.eligible()).isFalse();
            assertThat(result.reason()).isEqualTo("Low trust (0.40): PAY_TO_APPLY");
        }

        @Test
        void aLocalPostingWithAWorkArrangementTheUserExcludesIsRejected() {
            var remoteOnly = prefs(List.of(), List.of("REMOTE"), List.of(), List.of(), List.of(), 2);

            Eligibility onsite = EligibilityFilter.check(posting("Backend Engineer", "Cairo", "ONSITE", null), remoteOnly, NOW);

            assertThat(onsite.eligible()).isFalse();
            assertThat(onsite.reason()).isEqualTo("Onsite role, and the profile excludes onsite");
            assertThat(EligibilityFilter.check(posting("Backend Engineer", "Cairo", "UNKNOWN", null), remoteOnly, NOW)
                    .eligible()).isTrue();
        }

        @Test
        void ingestionsLevelMustBeOneTheUserAskedFor() {
            Eligibility senior = EligibilityFilter.check(structured("SENIOR", null, 0.9, "Fresh graduates."), STUDENT, NOW);

            assertThat(senior.eligible()).isFalse();
            assertThat(senior.reason()).isEqualTo("Level SENIOR is not in the profile");
        }

        @Test
        void aStructuredEntryLevelCountsAsTheEarlyCareerSignal() {
            String longText = "Build services. ".repeat(60);

            assertThat(EligibilityFilter.check(structured("JUNIOR", null, 0.9, longText), STUDENT, NOW).eligible()).isTrue();
            assertThat(EligibilityFilter.check(structured("ENTRY", null, 0.9, longText), STUDENT, NOW).eligible()).isTrue();
        }

        @Test
        void theStructuredJobTypeIsUsedWhenTheTitleSaysNothing() {
            assertThat(EligibilityFilter.check(structured(null, "INTERNSHIP", 0.9, "Fresh graduates."), STUDENT, NOW).reason())
                    .isEqualTo("In Egypt, internship");
            assertThat(EligibilityFilter.check(structured(null, "PART_TIME", 0.9, "Fresh graduates."), STUDENT, NOW).reason())
                    .isEqualTo("Job type part-time is not in the profile");
        }

        @Test
        void noJobTypesMeansAnyJobType() {
            var any = prefs(List.of(), List.of(), List.of(), List.of(), List.of(), 2);

            assertThat(EligibilityFilter.check(structured(null, "CONTRACT", 0.9, "x"), any, NOW).reason())
                    .isEqualTo("In Egypt, contract");
        }

        @Test
        void theUsersOwnCitiesCountAsLocal() {
            var tanta = new MatchingPreferences(List.of(), List.of(), List.of("Tanta"), List.of(), List.of(), 7,
                    List.of(), List.of(), 2, null);

            assertThat(EligibilityFilter.check(posting("Backend Engineer", "Tanta", null, null), tanta, NOW).reason())
                    .isEqualTo("In Egypt, full-time");
        }

        @Test
        void theAgeLimitComesFromThePreferences() {
            var threeWeeks = new MatchingPreferences(List.of(), List.of(), List.of(), List.of(), List.of(), 21,
                    List.of(), List.of(), 2, null);
            var tenDaysOld = view("Backend Engineer", "Cairo", null, "x", null, null, NOW.minus(Duration.ofDays(10)));

            assertThat(EligibilityFilter.check(tenDaysOld, threeWeeks, NOW).eligible()).isTrue();
            assertThat(EligibilityFilter.check(tenDaysOld, STUDENT, NOW).reason()).isEqualTo("Older than 7 days");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"Home based - Worldwide", "Home based - EMEA", "Home Based - Americas; Home based - EMEA",
            "Port Said", "Benha, Al Qalyubiyah", "Gharbyia", "10th of Ramadan City"})
    void homeBasedJobsAndEgyptianCitiesWithoutTheCountryAreWithinReach(String location) {
        assertThat(EligibilityFilter.check(posting("Backend Intern", location, null, null), Fixtures.student(), NOW)
                .eligible()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Home Based - Americas", "Home Based - APAC", "Homeoffice", "Suezmax Terminal, Rotterdam"})
    void homeBasedJobsElsewhereAreNot(String location) {
        assertThat(EligibilityFilter.check(posting("Backend Intern", location, null, null), Fixtures.student(), NOW)
                .eligible()).isFalse();
    }
}
