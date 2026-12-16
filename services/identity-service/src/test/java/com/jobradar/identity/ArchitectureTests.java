package com.jobradar.identity;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** Enforces the package layout of docs/v2/15-engineering-guide.md. */
@AnalyzeClasses(packages = "com.jobradar.identity", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTests {

    @ArchTest
    static final ArchRule domainIsFrameworkFree = noClasses().that().resideInAPackage("..identity.domain..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "org.springframework..", "..identity.api..", "..identity.application..", "..identity.infra..",
                    "..identity.config..", "com.jobradar.starter..")
            .because("the domain holds pure rules; only Jakarta Persistence annotations are allowed");

    @ArchTest
    static final ArchRule applicationDoesNotKnowTheEdges = noClasses().that().resideInAPackage("..identity.application..")
            .should().dependOnClassesThat().resideInAnyPackage("..identity.api..", "..identity.infra..")
            .because("use cases talk to persistence and crypto through ports");

    @ArchTest
    static final ArchRule apiDoesNotReachIntoInfrastructure = noClasses().that().resideInAPackage("..identity.api..")
            .should().dependOnClassesThat().resideInAnyPackage("..identity.infra..");

    @ArchTest
    static final ArchRule infraDoesNotDependOnTheApi = noClasses().that().resideInAPackage("..identity.infra..")
            .should().dependOnClassesThat().resideInAnyPackage("..identity.api..");

    @ArchTest
    static final ArchRule controllersLiveInTheApi = classes().that()
            .areAnnotatedWith(org.springframework.web.bind.annotation.RestController.class)
            .should().resideInAPackage("..identity.api..");

    @ArchTest
    static final ArchRule repositoriesAreAccessedThroughPorts = classes().that().resideInAPackage("..infra.persistence..")
            .should().notBePublic()
            .because("other layers depend on the application ports, never on Spring Data interfaces");

    /** {@code config} is the composition root: it may wire anything, so edges out of it are not cycles. */
    @ArchTest
    static final ArchRule noCycles = slices().matching("com.jobradar.identity.(*)..").should().beFreeOfCycles()
            .ignoreDependency(JavaClass.Predicates.resideInAPackage("..identity.config.."), DescribedPredicate.alwaysTrue());
}
