package com.jobradar.profile.domain.cv;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.jobradar.profile.domain.BulletSection;
import com.jobradar.profile.domain.Link;
import org.junit.jupiter.api.Test;

class CvTextParserTest {

    private final CvTextParser parser = new CvTextParser();

    private static final String CV = """
            Jane Doe
            Cairo, Egypt | +20 100 123 4567 | jane.doe@example.com
            github.com/janedoe | https://www.linkedin.com/in/jane-doe

            SUMMARY
            Backend engineer who likes boring, reliable systems.

            EXPERIENCE
            Acme Corp — Backend Intern                                   Jun 2025 – Sep 2025
            • Built 15+ REST services with Spring Boot and PostgreSQL, serving the payments team
            and two partner banks.
            • Cut p95 latency by 40% by adding Redis caching.
            Globex | Software Engineering Intern | 2024 - 2024
            - Automated nightly reports with Python.

            Projects
            JobRadar
            1. Job-search copilot with Kafka, pgvector and an LLM agent; 12 microservices with
            transactional outbox.

            Technical Skills
            Languages: Java, Python, SQL
            Frameworks: Spring Boot, React

            Education
            German University in Cairo
            B.Sc. Computer Engineering 2021 – 2026

            Languages
            Arabic (native), English (fluent)
            """;

    @Test
    void extractsHeaderFields() {
        ParsedCv.Header header = parser.parse(CV).header();
        assertThat(header.fullName()).isEqualTo("Jane Doe");
        assertThat(header.email()).isEqualTo("jane.doe@example.com");
        assertThat(header.phone()).isEqualTo("+20 100 123 4567");
        assertThat(header.location()).isEqualTo("Cairo, Egypt");
        assertThat(header.links()).containsExactly(
                new Link("GitHub", "https://github.com/janedoe"),
                new Link("LinkedIn", "https://www.linkedin.com/in/jane-doe"));
        assertThat(header.languages()).containsExactly("Arabic (native)", "English (fluent)");
    }

    @Test
    void splitsSectionsIntoBulletsUnderTheirGroups() {
        assertThat(parser.parse(CV).bullets())
                .extracting(ParsedCv.Bullet::section, ParsedCv.Bullet::group, ParsedCv.Bullet::text)
                .containsExactly(
                        tuple(BulletSection.EXPERIENCE, "Acme Corp — Backend Intern",
                                "Built 15+ REST services with Spring Boot and PostgreSQL, serving the payments team"
                                        + " and two partner banks."),
                        tuple(BulletSection.EXPERIENCE, "Acme Corp — Backend Intern",
                                "Cut p95 latency by 40% by adding Redis caching."),
                        tuple(BulletSection.EXPERIENCE, "Globex — Software Engineering Intern",
                                "Automated nightly reports with Python."),
                        tuple(BulletSection.PROJECT, "JobRadar",
                                "Job-search copilot with Kafka, pgvector and an LLM agent; 12 microservices with"
                                        + " transactional outbox."),
                        tuple(BulletSection.SKILL, null, "Languages: Java, Python, SQL"),
                        tuple(BulletSection.SKILL, null, "Frameworks: Spring Boot, React"),
                        tuple(BulletSection.EDUCATION, "German University in Cairo — B.Sc. Computer Engineering",
                                "German University in Cairo — B.Sc. Computer Engineering"));
    }

    @Test
    void summaryProseIsNotTurnedIntoBullets() {
        assertThat(parser.parse(CV).bullets()).noneMatch(b -> b.text().contains("boring"));
    }

    @Test
    void wrappedLinesAfterALongLineAreJoined() {
        String text = """
                Experience
                Initech — Developer
                • Migrated the monolith's reporting module to an event-driven architecture
                Kafka consumers now process every order in under a second.
                • Short one
                Next Company — Engineer
                """;
        assertThat(parser.parse(text).bullets())
                .extracting(ParsedCv.Bullet::group, ParsedCv.Bullet::text)
                .containsExactly(
                        tuple("Initech — Developer", "Migrated the monolith's reporting module to an event-driven"
                                + " architecture Kafka consumers now process every order in under a second."),
                        tuple("Initech — Developer", "Short one"));
    }

    @Test
    void aShortLineAfterAShortBulletStartsANewGroup() {
        String text = """
                Projects
                Alpha
                • Did alpha things
                Beta
                • Did beta things
                """;
        assertThat(parser.parse(text).bullets())
                .extracting(ParsedCv.Bullet::group)
                .containsExactly("Alpha", "Beta");
    }

    @Test
    void textWithoutHeadingsYieldsAHeaderButNoBullets() {
        ParsedCv parsed = parser.parse("John Smith\njohn@example.com\nSome free text that is not a CV");
        assertThat(parsed.bullets()).isEmpty();
        assertThat(parsed.header().email()).isEqualTo("john@example.com");
        assertThat(parsed.header().fullName()).isEqualTo("John Smith");
    }

    @Test
    void pageNumbersAreIgnored() {
        String text = "Skills\nJava, SQL\n2 / 3\nPage 3\nDocker";
        assertThat(parser.parse(text).bullets()).extracting(ParsedCv.Bullet::text).containsExactly("Java, SQL", "Docker");
    }

    @Test
    void emptyInputIsHarmless() {
        assertThat(parser.parse("").bullets()).isEmpty();
        assertThat(parser.parse(null).header().email()).isNull();
    }
}
