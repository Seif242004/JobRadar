package com.jobradar.ingestion.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class AtsDetectorTests {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            https://boards.greenhouse.io/acme                                         | greenhouse      | acme
            <a href="https://job-boards.greenhouse.io/gitlab/jobs/8771512002">Apply</a> | greenhouse      | gitlab
            https://job-boards.eu.greenhouse.io/acme                                  | greenhouse      | acme
            <script src="https://boards.greenhouse.io/embed/job_board/js?for=acme">    | greenhouse      | acme
            https://boards-api.greenhouse.io/v1/boards/acme/jobs                      | greenhouse      | acme
            https://jobs.ashbyhq.com/thndr                                             | ashby          | thndr
            https://jobs.lever.co/Bosta                                               | lever           | Bosta
            <a href="https://jobs.lever.co/Bosta/002239d4/apply">                      | lever           | Bosta
            https://apply.workable.com/moneyfellows/                                  | workable        | moneyfellows
            https://apply.workable.com/api/v1/widget/accounts/acme                    | workable        | acme
            <a href="https://acme.workable.com/jobs/1">                                | workable        | acme
            https://jobs.smartrecruiters.com/Acme/743999                              | smartrecruiters | Acme
            https://careers.smartrecruiters.com/Acme                                  | smartrecruiters | Acme
            https://api.smartrecruiters.com/v1/companies/Acme/postings               | smartrecruiters | Acme
            <a href="https://samplelabs.recruitee.com/o/frontend">                     | recruitee       | samplelabs
            https://samplehr.breezy.hr/p/a1b2-devops                                  | breezy          | samplehr
            <iframe src="https://samplegmbh.jobs.personio.de/?language=en">            | personio        | samplegmbh
            https://acme.jobs.personio.com/job/1                                      | personio        | acme
            https://acme.wd1.myworkdayjobs.com/en-US/External/job/Cairo/1             | workday         | acme.wd1.myworkdayjobs.com/External
            https://acme.wd5.myworkdayjobs.com/Careers                                | workday         | acme.wd5.myworkdayjobs.com/Careers
            """)
    void findsTheBoardInUrlsAndPageMarkup(String text, String atsType, String token) {
        assertThat(AtsDetector.detect(text)).contains(new AtsBoard(atsType, token));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<html><body><h1>Careers</h1><a href=\"/careers/backend-engineer\">Backend Engineer</a></body></html>",
        // Links to the ATS vendors themselves are not boards.
        "<a href=\"https://www.workable.com\">Powered by Workable</a>",
        "<a href=\"https://jobs.workable.com/search\">More jobs</a>",
        "https://www.greenhouse.io/",
        "<a href=\"https://www.recruitee.com\">Recruitee</a>",
        "<a href=\"https://app.recruitee.com/\">Log in</a>",
        ""
    })
    void aPageWithNoBoardLinkHasNoAts(String text) {
        assertThat(AtsDetector.detect(text)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            https://boards.greenhouse.io/acme/jobs/4012345                                 | greenhouse | acme         | 4012345
            https://job-boards.greenhouse.io/gitlab/jobs/8771512002?gh_src=x                | greenhouse | gitlab       | 8771512002
            https://jobs.lever.co/Bosta/002239d4-d595-468f-8a2b-de9b6f3ff549/apply          | lever      | Bosta        | 002239d4-d595-468f-8a2b-de9b6f3ff549
            https://jobs.ashbyhq.com/thndr/706a3396-c21e-4803-8648-f6e590e41b08/application | ashby      | thndr        | 706a3396-c21e-4803-8648-f6e590e41b08
            https://apply.workable.com/foodics/j/78090B0EF3/                                | workable   | foodics      | 78090B0EF3
            """)
    void findsTheJobInAPastedLink(String url, String atsType, String token, String jobId) {
        assertThat(AtsDetector.detectJob(url)).contains(new AtsJobRef(atsType, token, jobId));
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://boards.greenhouse.io/acme", "https://jobs.lever.co/Bosta", "https://acme.com/jobs/1"})
    void aBoardPageOrAnotherSiteIsNotAJobLink(String url) {
        assertThat(AtsDetector.detectJob(url)).isEmpty();
    }
}
