package com.jobradar.gateway;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

class ArchitectureTests {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.jobradar.gateway");

    @Test
    void staysReactive() {
        noClasses().should().dependOnClassesThat().resideInAnyPackage("jakarta.servlet..",
                        "org.springframework.web.servlet..", "org.springframework.security.web.SecurityFilterChain",
                        "org.springframework.security.config.annotation.web.builders..")
                .because("the gateway runs on WebFlux; servlet APIs would block its event loop")
                .check(CLASSES);
    }

    @Test
    void doesNotBlock() {
        noClasses().should().callMethod(reactor.core.publisher.Mono.class, "block")
                .orShould().callMethod(reactor.core.publisher.Flux.class, "blockFirst")
                .orShould().callMethod(reactor.core.publisher.Flux.class, "blockLast")
                .because("blocking on a Netty event loop stalls every request")
                .check(CLASSES);
    }

    @Test
    void edgeFiltersDoNotKnowAboutRoutingOrSecurity() {
        noClasses().that().resideInAPackage("..gateway.filter..")
                .should().dependOnClassesThat().resideInAnyPackage("..gateway.routing..", "..gateway.security..",
                        "..gateway.ratelimit..")
                .check(CLASSES);
    }

    @Test
    void routingHasNoKnowledgeOfSecurity() {
        noClasses().that().resideInAPackage("..gateway.routing..")
                .should().dependOnClassesThat().resideInAPackage("..gateway.security..")
                .check(CLASSES);
    }

    @Test
    void hasNoPackageCycles() {
        slices().matching("com.jobradar.gateway.(*)..").should().beFreeOfCycles().check(CLASSES);
    }
}
