package com.jobradar.profile.domain.validation;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobradar.profile.domain.SuggestionFlag;
import com.jobradar.profile.domain.ValidationOutcome;
import org.junit.jupiter.api.Test;

class NoInventionValidatorTest {

    private static final String ORIGINAL = "Built 15+ REST services with Spring Boot and PostgreSQL.";

    private final SkillDictionary dictionary = SkillDictionary.of(
            "Java", "Spring Boot", "PostgreSQL|postgres", "Kubernetes|k8s", "Docker", "Redis", "!REST|restful",
            "Kafka|apache kafka", "TypeScript|ts");

    private final NoInventionValidator validator = new NoInventionValidator(dictionary, 220);

    private final ProfileCorpus profile = ProfileCorpus.of(
            ORIGINAL,
            "Acme — Backend Intern",
            "Java", "Spring Boot", "Docker",
            "Containerised the payment service with Docker, reducing setup time by 30%.");

    @Test
    void aFaithfulRewordingIsClean() {
        ValidationOutcome outcome = validator.validate(
                "Designed and built 15+ RESTful services using Spring Boot and Postgres.", ORIGINAL, profile);
        assertThat(outcome.clean()).as(outcome.details().toString()).isTrue();
    }

    @Test
    void flagsADictionarySkillTheProfileNeverMentions() {
        ValidationOutcome outcome = validator.validate(
                "Built 15+ REST services with Spring Boot, PostgreSQL and Kubernetes.", ORIGINAL, profile);
        assertThat(outcome.flags()).containsExactly(SuggestionFlag.NEW_SKILL);
        assertThat(outcome.details()).containsExactly("NEW_SKILL: Kubernetes");
    }

    @Test
    void flagsTechLookingTokensTheDictionaryDoesNotKnow() {
        ValidationOutcome outcome = validator.validate(
                "Built 15+ REST services with Spring Boot on GCP, fronted by an Envoy gateway and GraphQL.",
                ORIGINAL, profile);
        assertThat(outcome.flags()).containsExactly(SuggestionFlag.NEW_SKILL);
        assertThat(outcome.details().getFirst()).contains("GCP", "Envoy", "GraphQL");
    }

    @Test
    void skillsElsewhereInTheProfileAreNotNew() {
        ValidationOutcome outcome = validator.validate(
                "Built 15+ REST services with Spring Boot and PostgreSQL, shipped in Docker images.", ORIGINAL, profile);
        assertThat(outcome.flags()).doesNotContain(SuggestionFlag.NEW_SKILL);
    }

    @Test
    void sentenceInitialCapitalsAndCommonAcronymsAreNotSkills() {
        ValidationOutcome outcome = validator.validate(
                "Delivered 15+ REST services with Spring Boot and PostgreSQL. Reviewed the API with the CTO in June.",
                ORIGINAL, profile);
        assertThat(outcome.flags()).doesNotContain(SuggestionFlag.NEW_SKILL);
    }

    @Test
    void flagsNumbersMissingFromTheOriginalBullet() {
        ValidationOutcome outcome = validator.validate(
                "Built 15+ REST services with Spring Boot and PostgreSQL, cutting latency by 40%.", ORIGINAL, profile);
        assertThat(outcome.flags()).containsExactly(SuggestionFlag.NEW_NUMBER);
        assertThat(outcome.details()).containsExactly("NEW_NUMBER: 40%");
    }

    @Test
    void aNumberFromAnotherBulletIsStillNewForThisOne() {
        // 30% is true of the Docker bullet, not of this one: moving it would misstate a fact.
        ValidationOutcome outcome = validator.validate(
                "Built 15+ REST services with Spring Boot and PostgreSQL, 30% faster.", ORIGINAL, profile);
        assertThat(outcome.flags()).contains(SuggestionFlag.NEW_NUMBER);
    }

    @Test
    void forANewBulletTheWholeProfileIsTheReference() {
        assertThat(validator.validate("Cut setup time by 30% with Docker.", null, profile).clean()).isTrue();
        assertThat(validator.validate("Cut setup time by 55% with Docker.", null, profile).flags())
                .containsExactly(SuggestionFlag.NEW_NUMBER);
    }

    @Test
    void flagsTextLongerThanTheLimit() {
        String longText = ORIGINAL + " " + "Maintained the services and documented them for the team. ".repeat(4);
        ValidationOutcome outcome = validator.validate(longText, ORIGINAL, profile);
        assertThat(outcome.flags()).contains(SuggestionFlag.LONGER_THAN_LIMIT);
        assertThat(outcome.details()).anySatisfy(d -> assertThat(d).startsWith("LONGER_THAN_LIMIT: ").endsWith("> 220 characters"));
    }

    @Test
    void reportsEveryProblemAtOnce() {
        String text = "Built 25 REST services with Spring Boot, PostgreSQL and Redis. "
                + "Mentored the team on clean code, reviews and testing practices for a long and productive year.";
        ValidationOutcome outcome = validator.validate(text, ORIGINAL, profile);
        assertThat(outcome.flags()).containsExactlyInAnyOrder(
                SuggestionFlag.NEW_SKILL, SuggestionFlag.NEW_NUMBER);
    }
}
