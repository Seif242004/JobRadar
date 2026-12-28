package com.jobradar.matching.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.matching.Fixtures;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class WordFitTest {

    private static final List<WordFit.Line> DEVELOPER = lines("Languages: Java, Python, SQL",
            "Tools: Spring Boot, PostgreSQL, Docker", "Wrote a booking service in Java with Spring Boot tests",
            "Served coffee at the campus cafe");
    private static final List<WordFit.Line> ACCOUNTANT = lines("Software: Excel, SAP, QuickBooks",
            "Reconciled 3 bank accounts each month and cleared 120 open items", "Prepared VAT returns for 14 clients");

    private static final PostingSnapshot BACKEND = Fixtures.posting("Backend Developer", "Cairo", null,
            "You will write Java services with Spring Boot, PostgreSQL and Docker, and test them well.");
    private static final PostingSnapshot ACCOUNTS = Fixtures.posting("Accountant", "Cairo", null,
            "Reconcile bank accounts, prepare VAT returns and post invoices in SAP. Excel is a must.");

    private static List<WordFit.Line> lines(String... texts) {
        return List.of(texts).stream().map(t -> WordFit.Line.of(UUID.randomUUID(), t)).toList();
    }

    private static double fit(PostingSnapshot posting, List<WordFit.Line> cv) {
        return FitMapping.DEFAULT.fitOf(WordFit.nearest(posting, cv, 5)).orElse(0);
    }

    @Test
    void theJobOfTheirOwnKindFitsAndTheOtherDoesNot() {
        assertThat(fit(BACKEND, DEVELOPER)).isGreaterThan(55);
        assertThat(fit(ACCOUNTS, ACCOUNTANT)).isGreaterThan(50);
        assertThat(fit(BACKEND, ACCOUNTANT)).isLessThan(20);
        assertThat(fit(ACCOUNTS, DEVELOPER)).isLessThan(20);
    }

    @Test
    void theNearestLinesComeFirstAndALineWithNothingInCommonIsLeftOut() {
        var near = WordFit.nearest(BACKEND, DEVELOPER, 5);

        assertThat(near).extracting(NearBullet::text).hasSize(3).doesNotContain("Served coffee at the campus cafe");
        assertThat(near.getFirst().similarity()).isGreaterThanOrEqualTo(near.getLast().similarity());
        assertThat(near).allSatisfy(n -> assertThat(n.similarity()).isBetween(0.30, 0.72));
        assertThat(WordFit.nearest(BACKEND, DEVELOPER, 2)).hasSize(2);
    }

    @Test
    void wordsOfAnyPostingCountNothing() {
        var vague = lines("Worked with the team to support clients and improve the process");
        var posting = Fixtures.posting("Team Lead", "Cairo", null, "Work with our team, support clients and own the process.");
        assertThat(WordFit.nearest(posting, vague, 5)).isEmpty();
        assertThat(WordFit.nearest(Fixtures.posting("Engineer", null, null, null), DEVELOPER, 5)).isEmpty();
        assertThat(WordFit.nearest(BACKEND, List.of(), 5)).isEmpty();
    }

    @Test
    void namesAreToldFromOrdinaryWords() {
        var line = WordFit.Line.of(UUID.randomUUID(), "Automated invoices in SAP, Power BI and C# with 3 macros");
        assertThat(line.named()).contains("sap", "power", "bi", "c#").doesNotContain("automated");
        assertThat(line.plain()).contains("automated", "invoice", "macro").doesNotContain("3");
    }
}
